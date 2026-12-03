def call(Map cfg = [:]) {
  if (!cfg.image?.toString()?.trim()) {
    error("trivyScan: 'image' parameter is required")
  }

  String image = cfg.image.toString().trim()
  String severity = (cfg.severity ?: 'CRITICAL,HIGH').toString()
  int exitCode = cfg.containsKey('exitCode') ? (cfg.exitCode as int) : 1
  String cacheDir = (cfg.cacheDir ?: '/tmp/trivy-cache').toString()
  String safeName = image.replaceAll('[^a-zA-Z0-9._-]', '_')

  sh """
    mkdir -p "${cacheDir}" trivy-reports
    trivy image \
      --cache-dir "${cacheDir}" \
      --severity "${severity}" \
      --ignore-unfixed \
      --no-progress \
      --format json \
      --output "trivy-reports/${safeName}.json" \
      "${image}"

    trivy image \
      --cache-dir "${cacheDir}" \
      --exit-code ${exitCode} \
      --severity "${severity}" \
      --ignore-unfixed \
      --no-progress \
      --format table \
      --output "trivy-reports/${safeName}.txt" \
      "${image}"
  """

  archiveArtifacts artifacts: "trivy-reports/${safeName}.*", allowEmptyArchive: true
}
