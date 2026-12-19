# Lance l'orchestrateur UniShop v3 (Camunda 7) sur http://localhost:8090
# L'API UniShop v2 doit tourner sur http://localhost:8082 (lancer.ps1 du projet UniShop-v2-REST).
$env:PATH = "C:\apache-maven-3.9.16\bin;" + $env:PATH
$env:JAVA_HOME = "C:\java\jdk-21.0.13.1+2"
Set-Location $PSScriptRoot
mvn spring-boot:run
