package tn.unishop.soa.web;

import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.history.HistoricActivityInstance;
import org.camunda.bpm.engine.history.HistoricProcessInstance;
import org.camunda.bpm.engine.history.HistoricVariableInstance;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le processus orchestré est lui-même exposé comme un service Web (service composite) :
 * un client démarre « traiter une commande » sans connaître les services UniShop appelés.
 *
 * POST /api/orchestration/commandes  {"nom":"...","email":"...","produitId":2,"quantite":1}
 * GET  /api/orchestration/commandes/{instanceId}  -> état, étapes exécutées, variables
 *
 * L'API REST standard du moteur reste disponible sur /engine-rest.
 */
@RestController
@RequestMapping("/api/orchestration/commandes")
public class OrchestrationController {

    public static final String PROCESSUS = "traitement-commande";

    private final RuntimeService runtime;
    private final HistoryService historique;

    public OrchestrationController(RuntimeService runtime, HistoryService historique) {
        this.runtime = runtime;
        this.historique = historique;
    }

    public record DemandeCommande(String nom, String email, Long produitId, Long quantite) { }

    @PostMapping
    public ResponseEntity<Map<String, Object>> demarrer(@RequestBody DemandeCommande demande) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("nom", demande.nom());
        variables.put("email", demande.email());
        variables.put("produitId", demande.produitId());
        variables.put("quantite", demande.quantite());

        ProcessInstance instance = runtime.startProcessInstanceByKey(PROCESSUS, variables);
        return ResponseEntity.status(HttpStatus.CREATED).body(etat(instance.getId()));
    }

    @GetMapping("/{instanceId}")
    public ResponseEntity<Map<String, Object>> consulter(@PathVariable String instanceId) {
        if (historique.createHistoricProcessInstanceQuery().processInstanceId(instanceId).count() == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(etat(instanceId));
    }

    private Map<String, Object> etat(String instanceId) {
        HistoricProcessInstance hpi = historique.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId).singleResult();

        List<String> etapes = historique.createHistoricActivityInstanceQuery()
                .processInstanceId(instanceId).orderPartiallyByOccurrence().asc().list().stream()
                .filter(a -> a.getActivityName() != null)
                .map(HistoricActivityInstance::getActivityName)
                .toList();

        Map<String, Object> variables = new LinkedHashMap<>();
        for (HistoricVariableInstance v : historique.createHistoricVariableInstanceQuery()
                .processInstanceId(instanceId).list()) {
            variables.put(v.getName(), v.getValue());
        }

        Map<String, Object> etat = new LinkedHashMap<>();
        etat.put("instanceId", instanceId);
        etat.put("etat", hpi.getState());
        etat.put("etapes", etapes);
        etat.put("variables", variables);
        return etat;
    }
}
