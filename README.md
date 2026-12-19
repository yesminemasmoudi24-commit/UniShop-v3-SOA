# UniShop v3 – Architecture SOA : orchestration BPMN 2.0 (Évaluation 3)

Cette version ajoute un **orchestrateur BPMN** : Camunda 7.24 embarqué dans Spring Boot. Il coordonne les **services Web REST de UniShop** (API de l'évaluation 2) pour exécuter le processus métier « Traitement d'une commande ».

## 1. Architecture

```mermaid
flowchart LR
    U["Client<br/>(Tasklist, script, autre application)"] -->|démarre le processus| O
    G["Gestionnaire (john)<br/>Tasklist"] -->|valide / rejette| O
    subgraph O["Orchestrateur UniShop v3 – port 8090"]
      P["Processus BPMN<br/>traitement-commande"] --> D["Délégués Java<br/>(tâches de service)"]
      D --> C["UniShopClient<br/>(consommateur REST)"]
    end
    C -->|"GET /api/produits/{id}<br/>GET .../disponibilite<br/>POST /api/commandes<br/>PATCH .../statut"| S["Fournisseur de services<br/>UniShop v2 – port 8082"]
    S --> DB[("MariaDB<br/>unishop_db")]
    O --> CDB[("H2<br/>base du moteur")]
```

| Rôle SOA | Composant |
|---|---|
| Fournisseur de services | UniShop v2 : API REST (produits, disponibilité, commandes, statut) |
| Consommateur de services | `UniShopClient` + délégués Java de l'orchestrateur |
| Orchestrateur | moteur Camunda : exécute le BPMN, garde l'état, gère erreurs et reprises |
| Service composite exposé | `POST /api/orchestration/commandes` et l'API du moteur `/engine-rest` |
| Acteur humain | groupe `gestionnaires` (john/john) dans Tasklist |

## 2. Processus BPMN : `traitement-commande`

Fichier : `src/main/resources/traitement-commande.bpmn`. Il s'ouvre dans **Camunda Modeler** et il est déployé automatiquement au démarrage.

| # | Élément BPMN | Type | Service UniShop appelé |
|---|---|---|---|
| 1 | Nouvelle commande | événement de début + formulaire (nom, e-mail, produit, quantité) | — |
| 2 | Vérifier la disponibilité | tâche de service (`VerifierDisponibiliteDelegate`) | `GET /api/produits/{id}`, `GET /api/produits/{id}/disponibilite` |
| 3 | Quantité disponible ? | passerelle exclusive | — |
| 4 | Enregistrer la commande | tâche de service (`EnregistrerCommandeDelegate`) | `POST /api/commandes` |
| 5 | Valider la commande | **tâche utilisateur**, groupe `gestionnaires` | — |
| 6 | Commande validée ? | passerelle exclusive | — |
| 7 | Confirmer la commande | tâche de service (`ChangerStatutDelegate`, statut `CONFIRMEE`) | `PATCH /api/commandes/{id}/statut` |
| 8 | Expédier la commande | tâche de service (`ChangerStatutDelegate`, statut `EXPEDIEE`) | `PATCH /api/commandes/{id}/statut` |
| 9 | Annuler la commande | tâche de service (`ChangerStatutDelegate`, statut `ANNULEE`) : compensation, remise en stock | `PATCH /api/commandes/{id}/statut` |
| 10 | Erreur du service | événements d'erreur attachés aux tâches 2 et 4 | — |

Fins possibles : **Commande expédiée**, **Commande annulée**, **Commande refusée : stock insuffisant**, **Commande refusée par UniShop** (produit inconnu, conflit de stock, données invalides).

## 3. Logique d'orchestration

* **Le processus porte l'enchaînement, les services portent les règles.** UniShop sait calculer un total, réserver du stock ou annuler une commande, mais ignore l'ordre des étapes et la validation humaine. L'orchestrateur décide quoi appeler, quand et selon quelles conditions (passerelles `${disponible}`, `${approuvee}`).
* **Les données circulent par les variables du processus.** Elles viennent du formulaire de départ (`nom`, `email`, `produitId`, `quantite`) ou des réponses des services (`produitNom`, `commandeId`, `montantTotal`, `statut`). Chaque tâche lit ce dont elle a besoin et publie ses résultats.
* **Un délégué réutilisable.** Confirmer, expédier et annuler utilisent le même `ChangerStatutDelegate` ; le statut visé est un paramètre d'entrée du BPMN (`statutCible`).
* **Erreurs métier vs erreurs techniques.**
  * Une réponse 4xx du service (404 produit inconnu, 409 conflit de stock, 400 données invalides) devient une **erreur BPMN**. L'événement d'erreur la capture, et le processus suit un chemin prévu, avec `codeErreur` et `messageErreur` en variables.
  * Une API injoignable reste une exception technique. Grâce à `asyncBefore` et `failedJobRetryTimeCycle = R3/PT10S`, le moteur **réessaie 3 fois toutes les 10 s**, puis crée un **incident** visible et relançable dans Cockpit.
* **Compensation.** Si le gestionnaire rejette une commande déjà enregistrée (stock réservé), l'orchestrateur appelle l'annulation, qui remet le stock.
* **État et traçabilité.** Le moteur persiste chaque instance : une validation peut attendre des heures, et l'application peut redémarrer. Cockpit montre pour chaque instance le chemin suivi, les variables et les incidents.

## 4. Principes SOA mis en œuvre

| Principe | Mise en œuvre dans UniShop |
|---|---|
| Contrat de service standardisé | API REST JSON documentée par OpenAPI (`/swagger-ui.html` de la v2) ; codes HTTP normalisés |
| Couplage faible | l'orchestrateur ne connaît que l'URL et le contrat JSON (`unishop.api.url`), ni la base ni le code de UniShop ; deux applications, deux bases, deux ports |
| Abstraction | le processus manipule des tâches métier (« Enregistrer la commande ») ; les détails HTTP sont dans `UniShopClient` |
| Réutilisabilité | les mêmes services servent le client Web v2, Postman et l'orchestrateur ; un seul délégué pour trois changements de statut |
| Composabilité | plusieurs services élémentaires sont composés en un service de plus haut niveau, « traiter une commande », lui-même exposé en REST |
| Autonomie | chaque service garantit ses propres règles et transactions (stock, verrous) indépendamment de l'appelant |
| Sans état (services) | chaque appel REST est autonome ; l'état du processus est porté par l'orchestrateur |

## 5. Lancer

Prérequis : MySQL/MariaDB (XAMPP) démarré, puis **l'API v2 lancée** (`UniShop-v2-REST\lancer.ps1`, port 8082).

```powershell
powershell -ExecutionPolicy Bypass -File C:\Users\HP\Downloads\UniShop-v3-SOA\lancer.ps1
```

| Application | URL | Identifiants |
|---|---|---|
| Cockpit (définitions, instances, historique, incidents) | http://localhost:8090/camunda/app/cockpit/ | demo / demo |
| Tasklist (démarrer le processus, tâches humaines) | http://localhost:8090/camunda/app/tasklist/ | demo/demo ou john/john |
| Admin (utilisateurs, groupes) | http://localhost:8090/camunda/app/admin/ | demo / demo |
| API du moteur | http://localhost:8090/engine-rest | — |
| Service composite | `POST http://localhost:8090/api/orchestration/commandes` | — |

Démonstration via Tasklist : *Start process* → « Traitement d'une commande UniShop » → remplir le formulaire. Se connecter ensuite en **john**, *Claim* la tâche « Valider la commande », cocher ou non, puis *Complete*. Le résultat se suit dans Cockpit et se vérifie dans l'API v2 (`GET /api/commandes/{id}`).

## 6. Tests

```powershell
mvn test                                    # 5 scénarios du processus, services UniShop simulés
.\tests\demo-orchestration.ps1              # 4 scénarios de bout en bout sur l'API v2 réelle
```

| Scénario | Chemin attendu | Test JUnit | Démo |
|---|---|---|---|
| Commande validée | vérifier → enregistrer → valider → confirmer → expédier | `cheminNominal` | 1 |
| Commande rejetée | … → valider → annuler (stock restauré) | `rejetParLeGestionnaire` | 2 |
| Stock insuffisant | vérifier → fin « stock insuffisant », aucune commande créée | `stockInsuffisant` | 3 |
| Produit inconnu (404) | vérifier → erreur du service → fin « refusée par UniShop » | `produitInconnu` | 4 |
| Conflit de stock (409) | … → enregistrer → erreur du service → fin « refusée par UniShop » | `conflitLorsDeLEnregistrement` | — |
