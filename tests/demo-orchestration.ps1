<#
.SYNOPSIS
    Démonstration de l'orchestration : 4 scénarios exécutés par le moteur BPMN sur l'API UniShop réelle.
.DESCRIPTION
    Prérequis : l'API UniShop v2 (port 8082) ET l'orchestrateur v3 (port 8090) sont démarrés.
    La tâche humaine « Valider la commande » est complétée par le script via l'API REST de Camunda,
    comme le ferait john dans Tasklist.
#>
param(
    [string]$Orchestrateur = "http://localhost:8090",
    [string]$Api = "http://localhost:8082"
)
$ErrorActionPreference = 'Stop'

function Appel([string]$Methode, [string]$Url, $Corps = $null) {
    $p = @{ Uri = $Url; Method = $Methode; UseBasicParsing = $true; ContentType = 'application/json; charset=utf-8' }
    if ($null -ne $Corps) { $p.Body = [Text.Encoding]::UTF8.GetBytes(($Corps | ConvertTo-Json -Depth 6 -Compress)) }
    $r = Invoke-WebRequest @p
    $txt = [Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray())
    if ($txt) { return $txt | ConvertFrom-Json } else { return $null }
}

function Attendre([scriptblock]$Condition, [string]$Quoi) {
    for ($i = 0; $i -lt 40; $i++) {
        $res = & $Condition
        if ($res) { return $res }
        Start-Sleep -Milliseconds 500
    }
    throw "Délai dépassé en attendant : $Quoi"
}

function Etat([string]$Id) { Appel GET "$Orchestrateur/api/orchestration/commandes/$Id" }

function Afficher($Etat) {
    Write-Host ("    Étapes exécutées par l'orchestrateur : " + ($Etat.etapes -join ' -> ')) -ForegroundColor Gray
    $v = $Etat.variables
    if ($v.commandeId) { Write-Host "    commandeId=$($v.commandeId)  montant=$($v.montantTotal)  statut=$($v.statut)" -ForegroundColor Gray }
    if ($v.codeErreur) { Write-Host "    erreur du service : $($v.codeErreur) - $($v.messageErreur)" -ForegroundColor Gray }
}

function Scenario([string]$Titre, [hashtable]$Demande, $Approuver) {
    Write-Host ""
    Write-Host "=== $Titre ===" -ForegroundColor Cyan
    $stockAvant = $null
    try { $stockAvant = (Appel GET "$Api/api/produits/$($Demande.produitId)").stock } catch { }   # 404 pour un produit inexistant
    $inst = Appel POST "$Orchestrateur/api/orchestration/commandes" $Demande
    Write-Host "    Instance de processus démarrée : $($inst.instanceId)"

    if ($null -ne $Approuver) {
        $tache = Attendre { $t = @(Appel GET "$Orchestrateur/engine-rest/task?processInstanceId=$($inst.instanceId)"); if ($t.Count -gt 0) { $t[0] } } "la tâche humaine"
        $decision = if ($Approuver) { 'VALIDÉE' } else { 'REJETÉE' }
        Write-Host "    Tâche humaine « $($tache.name) » en attente -> le gestionnaire l'a $decision"
        Appel POST "$Orchestrateur/engine-rest/task/$($tache.id)/complete" @{ variables = @{ approuvee = @{ value = [bool]$Approuver; type = 'Boolean' } } } | Out-Null
    }

    $fin = Attendre { $e = Etat $inst.instanceId; if ($e.etat -ne 'ACTIVE') { $e } } "la fin du processus"
    Afficher $fin
    if ($fin.variables.commandeId) {
        $cmd = Appel GET "$Api/api/commandes/$($fin.variables.commandeId)"
        $stockApres = (Appel GET "$Api/api/produits/$($Demande.produitId)").stock
        Write-Host "    Vérification dans UniShop : commande $($cmd.id) au statut $($cmd.statut) ; stock $stockAvant -> $stockApres" -ForegroundColor Green
    } else {
        Write-Host "    Aucune commande créée dans UniShop (processus terminé sur « $($fin.etapes[-1]) »)" -ForegroundColor Green
    }
}

Write-Host "Orchestrateur : $Orchestrateur   |   Services UniShop : $Api" -ForegroundColor Cyan
Appel GET "$Api/api/produits" | Out-Null   # vérifie que l'API v2 répond

Scenario "1. Commande validée puis expédiée"          @{ nom = 'Client Demo'; email = 'demo@example.com'; produitId = 3; quantite = 1 } $true
Scenario "2. Commande rejetée par le gestionnaire"     @{ nom = 'Client Demo'; email = 'demo@example.com'; produitId = 3; quantite = 1 } $false
Scenario "3. Stock insuffisant"                        @{ nom = 'Client Demo'; email = 'demo@example.com'; produitId = 3; quantite = 100000 } $null
Scenario "4. Produit inexistant (erreur du service)"   @{ nom = 'Client Demo'; email = 'demo@example.com'; produitId = 999; quantite = 1 } $null

Write-Host ""
Write-Host "Historique complet : $Orchestrateur/camunda/app/cockpit/ (demo/demo)" -ForegroundColor Cyan
