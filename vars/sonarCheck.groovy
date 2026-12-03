def call(Map cfg = [:]) {
  if (!cfg.projectKey?.toString()?.trim()) {
    error("sonarCheck: 'projectKey' parameter is required")
  }

  String projectKey = cfg.projectKey.toString().trim()
  String sonarServer = (cfg.sonarServer ?: 'sonarqube').toString()
  boolean qualityGate = cfg.containsKey('qualityGate') ? (cfg.qualityGate as boolean) : true
  String sources = (cfg.sources ?: '.').toString()

  withSonarQubeEnv(sonarServer) {
    sh """
      sonar-scanner \
        -Dsonar.projectKey=${projectKey} \
        -Dsonar.sources=${sources}
    """
  }

  if (qualityGate) {
    timeout(time: 10, unit: 'MINUTES') {
      def qg = waitForQualityGate abortPipeline: true
      echo "SonarQube Quality Gate status: ${qg.status}"
    }
  }
}
