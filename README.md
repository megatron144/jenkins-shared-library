# Vanguard-CI Jenkins Shared Library

Drop-in DevSecOps pipeline steps for Jenkins Declarative Pipelines.

## 3-Line Security Gate Integration

```groovy
@Library('jenkins-shared-library@main') _
pipeline {
  agent any
  stages {
    stage('Vanguard Security Gate') { steps { vanguardAudit(apiUrl: 'http://localhost:4000', failOn: 'HIGH') } }
  }
}
```

## Available Steps

- `sonarCheck(projectKey, sonarServer='sonarqube', qualityGate=true)`
- `owaspScan(scanPath='.', failCvss=7, nvdCredentialsId='nvd-api-key')`
- `trivyScan(image, severity='CRITICAL,HIGH', exitCode=1)`
- `dockerBuildPush(image, tag, dockerfile, context='.', credentialsId='dockerhub-creds')`
- `updateGitOpsRepo(repoUrl, imageMap, credentialsId='github-pat', branch='main')`
- `vanguardAudit(apiUrl, apiKeyCredentialsId='vanguard-api-key', failOn='HIGH', targetBranch='origin/main', timeoutSec=120, pollSec=3, onServiceError='warn')`
