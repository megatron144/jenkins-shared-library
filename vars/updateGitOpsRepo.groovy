def call(Map cfg = [:]) {
  if (!cfg.repoUrl?.toString()?.trim()) {
    error("updateGitOpsRepo: 'repoUrl' parameter is required")
  }
  if (!(cfg.imageMap instanceof Map) || cfg.imageMap.isEmpty()) {
    error("updateGitOpsRepo: 'imageMap' (Map of image -> tag) is required")
  }

  String repoUrl = cfg.repoUrl.toString().trim()
  Map imageMap = cfg.imageMap
  String credentialsId = (cfg.credentialsId ?: 'github-pat').toString()
  String branch = (cfg.branch ?: 'main').toString()
  String overlayDir = (cfg.overlayDir ?: 'k8s/overlays/local').toString()

  String workDir = ".gitops-sync-${BUILD_NUMBER ?: 'local'}"

  withCredentials([usernamePassword(credentialsId: credentialsId, usernameVariable: 'GIT_USER', passwordVariable: 'GIT_TOKEN')]) {
    String authUrl = repoUrl.replaceFirst('^https://', "https://\${GIT_USER}:\${GIT_TOKEN}@")

    sh """
      rm -rf "${workDir}"
      git clone --branch "${branch}" "${authUrl}" "${workDir}"
      cd "${workDir}"
      git config user.name "vanguard-ci-bot"
      git config user.email "vanguard-ci-bot@users.noreply.github.com"
    """

    imageMap.each { img, newTag ->
      sh """
        cd "${workDir}/${overlayDir}"
        if command -v kustomize >/dev/null 2>&1; then
          kustomize edit set image "${img}=${img}:${newTag}"
        else
          sed -i.bak -E "/name: ${img.replace('/', '\\/')}/{n;s/newTag: .*/newTag: ${newTag}/;}" kustomization.yaml
          rm -f kustomization.yaml.bak
        fi
      """
    }

    sh """
      cd "${workDir}"
      if git diff --quiet; then
        echo "No GitOps image changes to commit."
        exit 0
      fi
      git add "${overlayDir}/kustomization.yaml"
      git commit -m "chore(gitops): bump vanguard images to ${imageMap.values().first()}"

      for attempt in 1 2 3; do
        git pull --rebase origin "${branch}"
        if git push origin "${branch}"; then
          echo "Pushed GitOps update on attempt \${attempt}"
          exit 0
        fi
        sleep 2
      done
      echo "Failed to push GitOps update after 3 attempts" >&2
      exit 1
    """
  }

  sh "rm -rf '${workDir}'"
}
