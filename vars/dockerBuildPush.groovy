def call(Map cfg = [:]) {
  if (!cfg.image?.toString()?.trim()) {
    error("dockerBuildPush: 'image' parameter is required")
  }
  if (!cfg.tag?.toString()?.trim()) {
    error("dockerBuildPush: 'tag' parameter is required")
  }
  if (!cfg.dockerfile?.toString()?.trim()) {
    error("dockerBuildPush: 'dockerfile' parameter is required")
  }

  String image = cfg.image.toString().trim()
  String tag = cfg.tag.toString().trim()
  String dockerfile = cfg.dockerfile.toString().trim()
  String context = (cfg.context ?: '.').toString().trim()
  String credentialsId = (cfg.credentialsId ?: 'dockerhub-creds').toString()
  boolean push = cfg.containsKey('push') ? (cfg.push as boolean) : true

  sh """
    docker build -f "${dockerfile}" -t "${image}:${tag}" -t "${image}:latest" "${context}"
  """

  if (!push) {
    return ''
  }

  String digest = ''
  withCredentials([usernamePassword(credentialsId: credentialsId, usernameVariable: 'DOCKER_USER', passwordVariable: 'DOCKER_PASS')]) {
    sh '''
      echo "$DOCKER_PASS" | docker login -u "$DOCKER_USER" --password-stdin
    '''
    sh """
      docker push "${image}:${tag}"
      docker push "${image}:latest"
    """
    digest = sh(
      script: "docker inspect --format='{{index .RepoDigests 0}}' '${image}:${tag}' 2>/dev/null || true",
      returnStdout: true
    ).trim()
    sh 'docker logout || true'
  }

  return digest
}
