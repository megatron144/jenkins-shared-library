def call(Map cfg = [:]) {
  if (!cfg.apiUrl?.toString()?.trim()) {
    error("vanguardAudit: 'apiUrl' parameter is required")
  }

  String apiUrl = cfg.apiUrl.toString().trim().replaceAll('/+$', '')
  String apiKeyCredentialsId = (cfg.apiKeyCredentialsId ?: 'vanguard-api-key').toString()
  String failOn = (cfg.failOn ?: 'HIGH').toString().toUpperCase()
  String targetBranch = (cfg.targetBranch ?: 'origin/main').toString()
  int timeoutSec = cfg.containsKey('timeoutSec') ? (cfg.timeoutSec as int) : 120
  int pollSec = cfg.containsKey('pollSec') ? (cfg.pollSec as int) : 3
  String onServiceError = (cfg.onServiceError ?: 'warn').toString().toLowerCase()

  List<String> validSeverities = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']
  if (!validSeverities.contains(failOn)) {
    error("vanguardAudit: 'failOn' must be one of ${validSeverities.join(', ')}")
  }
  if (!['warn', 'fail'].contains(onServiceError)) {
    error("vanguardAudit: 'onServiceError' must be 'warn' or 'fail'")
  }

  String diffContent = sh(
    script: """
      git diff "${targetBranch}...HEAD" 2>/dev/null || git diff HEAD~1..HEAD 2>/dev/null || true
    """,
    returnStdout: true
  )

  if (!diffContent?.trim()) {
    echo "vanguardAudit: empty git diff; skipping scan."
    return [status: 'skipped', severity: 'CLEAN']
  }

  def handleServiceOutage = { String msg ->
    if (onServiceError == 'fail') {
      error("vanguardAudit service error: ${msg}")
    } else {
      echo "WARN [vanguardAudit]: ${msg} (continuing because onServiceError='${onServiceError}')"
      return [status: 'service_error', severity: 'UNKNOWN']
    }
  }

  Map result = [:]

  withCredentials([string(credentialsId: apiKeyCredentialsId, variable: 'VANGUARD_API_KEY')]) {
    writeFile file: '.vanguard-diff.tmp', text: diffContent

    String submitOut = sh(
      script: """
        jq -nc --rawfile content .vanguard-diff.tmp '{
          type: "diff",
          source: "jenkins",
          filename: "pr.diff",
          content: \$content
        }' > .vanguard-payload.tmp

        curl -sS -w "\\n%{http_code}" -X POST "${apiUrl}/api/v1/scans" \
          -H "Content-Type: application/json" \
          -H "X-Vanguard-Key: \${VANGUARD_API_KEY}" \
          --data-binary @.vanguard-payload.tmp || true
      """,
      returnStdout: true
    ).trim()

    sh 'rm -f .vanguard-diff.tmp .vanguard-payload.tmp'

    def lines = submitOut.readLines()
    String httpCode = lines ? lines[-1] : '000'
    String respBody = lines.size() > 1 ? lines[0..-2].join('\n') : ''

    if (!['200', '202'].contains(httpCode)) {
      return handleServiceOutage("POST /api/v1/scans returned HTTP ${httpCode}: ${respBody}")
    }

    String scanId = sh(
      script: "printf '%s' '${respBody.replace("'", "'\\''")}' | jq -r '.scanId // empty'",
      returnStdout: true
    ).trim()

    if (!scanId) {
      return handleServiceOutage("Missing scanId in response: ${respBody}")
    }

    int maxAttempts = Math.max(1, (int) Math.ceil(timeoutSec / (double) pollSec))
    String scanJson = ''
    String scanStatus = ''

    for (int i = 0; i < maxAttempts; i++) {
      String pollOut = sh(
        script: """
          curl -sS -w "\\n%{http_code}" "${apiUrl}/api/v1/scans/${scanId}" \
            -H "X-Vanguard-Key: \${VANGUARD_API_KEY}" || true
        """,
        returnStdout: true
      ).trim()

      def pLines = pollOut.readLines()
      String pCode = pLines ? pLines[-1] : '000'
      String pBody = pLines.size() > 1 ? pLines[0..-2].join('\n') : ''

      if (pCode != '200') {
        return handleServiceOutage("GET /api/v1/scans/${scanId} returned HTTP ${pCode}")
      }

      scanJson = pBody
      writeFile file: '.vanguard-scan.tmp', text: scanJson
      scanStatus = sh(script: "jq -r '.status' .vanguard-scan.tmp", returnStdout: true).trim()

      if (scanStatus == 'completed' || scanStatus == 'failed') {
        break
      }
      sleep time: pollSec, unit: 'SECONDS'
    }

    if (scanStatus != 'completed') {
      sh 'rm -f .vanguard-scan.tmp'
      return handleServiceOutage("Scan ${scanId} did not complete (status=${scanStatus})")
    }

    String severity = sh(script: "jq -r '.severity' .vanguard-scan.tmp", returnStdout: true).trim()
    String mode = sh(script: "jq -r '.mode' .vanguard-scan.tmp", returnStdout: true).trim()
    String score = sh(script: "jq -r '.healthScore' .vanguard-scan.tmp", returnStdout: true).trim()
    String findingsTable = sh(
      script: """
        jq -r '
          if (.findings | length) == 0 then
            "No vulnerabilities detected."
          else
            (["SEVERITY\\tCWE\\tLOCATION\\tTITLE"] +
             [.findings[] | "\\(.severity)\\t\\(.cwe)\\t\\(.file):\\(.line)\\t\\(.title)"])
            | join("\\n")
          end
        ' .vanguard-scan.tmp
      """,
      returnStdout: true
    ).trim()

    sh 'rm -f .vanguard-scan.tmp'

    echo """
=== Vanguard-CI Security Gate Report ===
Scan ID      : ${scanId}
Mode         : ${mode}
Severity     : ${severity}
Health Score : ${score}/100
----------------------------------------
${findingsTable}
========================================
"""

    Map<String, Integer> rank = [CLEAN: 0, LOW: 1, MEDIUM: 2, HIGH: 3, CRITICAL: 4]
    int actualRank = rank.getOrDefault(severity, 0)
    int thresholdRank = rank.getOrDefault(failOn, 3)

    if (actualRank >= thresholdRank) {
      error("vanguardAudit blocked build: severity=${severity} meets/exceeds failOn=${failOn} (scanId=${scanId})")
    }

    result = [scanId: scanId, status: scanStatus, severity: severity, mode: mode]
  }

  return result
}
