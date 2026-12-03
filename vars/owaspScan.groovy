def call(Map cfg = [:]) {
  String scanPath = (cfg.scanPath ?: '.').toString()
  def failCvss = cfg.containsKey('failCvss') ? cfg.failCvss : 7
  String nvdCredentialsId = (cfg.nvdCredentialsId ?: 'nvd-api-key').toString()
  String reportDir = (cfg.reportDir ?: 'owasp-reports').toString()

  if (!(failCvss instanceof Number) || failCvss < 0 || failCvss > 10) {
    error("owaspScan: 'failCvss' must be a number between 0 and 10")
  }

  sh "mkdir -p ${reportDir}"

  withCredentials([string(credentialsId: nvdCredentialsId, variable: 'NVD_API_KEY')]) {
    sh """
      set +e
      if command -v dependency-check.sh >/dev/null 2>&1; then
        dependency-check.sh \
          --project vanguard-ci \
          --scan "${scanPath}" \
          --format ALL \
          --out "${reportDir}" \
          --failOnCVSS ${failCvss} \
          --nvdApiKey "\${NVD_API_KEY}"
        STATUS=\$?
      else
        docker run --rm \
          -v "\$(pwd):/src:ro" \
          -v "\$(pwd)/${reportDir}:/report" \
          owasp/dependency-check:latest \
          --project vanguard-ci \
          --scan "/src/${scanPath}" \
          --format ALL \
          --out /report \
          --failOnCVSS ${failCvss} \
          --nvdApiKey "\${NVD_API_KEY}"
        STATUS=\$?
      fi
      exit \$STATUS
    """
  }

  archiveArtifacts artifacts: "${reportDir}/*", allowEmptyArchive: true
  if (fileExists("${reportDir}/dependency-check-report.xml")) {
    try {
      dependencyCheckPublisher pattern: "${reportDir}/dependency-check-report.xml"
    } catch (Exception ex) {
      echo "dependencyCheckPublisher plugin unavailable; archived raw reports instead: ${ex.message}"
    }
  }
}
