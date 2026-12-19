package tn.unishop.soa;

import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.ManagementService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.camunda.bpm.engine.runtime.Job;
import org.camunda.bpm.engine.task.Task;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpClientErrorException;
import tn.unishop.soa.client.UniShopClient;
import tn.unishop.soa.client.UniShopClient.Commande;
import tn.unishop.soa.client.UniShopClient.Disponibilite;
import tn.unishop.soa.client.UniShopClient.Produit;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Teste la LOGIQUE D'ORCHESTRATION du processus BPMN, avec les services Web UniShop simulés :
 * quel chemin est suivi, quels services sont appelés et dans quel ordre.
 * Le moteur Camunda est réel ; l'exécuteur de tâches asynchrones est désactivé
 * pour que le test fasse avancer le processus pas à pas.
 */
@SpringBootTest(properties = {
        "camunda.bpm.job-execution.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:camunda-test;DB_CLOSE_DELAY=-1"
})
class ProcessusTraitementCommandeTest {

    @Autowired RuntimeService runtime;
    @Autowired TaskService taches;
    @Autowired ManagementService gestion;
    @Autowired HistoryService historique;

    @MockitoBean UniShopClient unishop;

    private static final Produit SOURIS = new Produit(2, "Souris sans fil", new BigDecimal("49.90"), 40);

    // ----------------------------------------------------------------- outils

    private String demarrer(long quantite) {
        return runtime.startProcessInstanceByKey("traitement-commande", Map.of(
                "nom", "Dupont", "email", "dupont@example.com", "produitId", 2L, "quantite", quantite)).getId();
    }

    /** Exécute les tâches asynchrones (asyncBefore) jusqu'à ce que le processus attende. */
    private void avancer(String instanceId) {
        List<Job> jobs;
        while (!(jobs = gestion.createJobQuery().processInstanceId(instanceId).list()).isEmpty()) {
            jobs.forEach(j -> gestion.executeJob(j.getId()));
        }
    }

    private boolean termineSur(String instanceId, String evenementFin) {
        return historique.createHistoricActivityInstanceQuery()
                .processInstanceId(instanceId).activityId(evenementFin).finished().count() == 1;
    }

    private Object variable(String instanceId, String nom) {
        return historique.createHistoricVariableInstanceQuery()
                .processInstanceId(instanceId).variableName(nom).singleResult().getValue();
    }

    private void produitEnStock() {
        when(unishop.produit(2)).thenReturn(SOURIS);
        when(unishop.disponibilite(2, 2)).thenReturn(new Disponibilite(2, 2, 40, true));
        when(unishop.passerCommande("Dupont", "dupont@example.com", 2, 2))
                .thenReturn(new Commande(7, "EN_ATTENTE", new BigDecimal("99.80")));
        when(unishop.changerStatut(eq(7), anyString()))
                .thenAnswer(inv -> new Commande(7, inv.getArgument(1), new BigDecimal("99.80")));
    }

    private Task tacheDeValidation(String instanceId) {
        return taches.createTaskQuery().processInstanceId(instanceId)
                .taskCandidateGroup("gestionnaires").singleResult();
    }

    // ----------------------------------------------------------------- scénarios

    @Test
    @DisplayName("Chemin nominal : disponibilité -> commande -> validation -> confirmation -> expédition")
    void cheminNominal() {
        produitEnStock();
        String id = demarrer(2);
        avancer(id);

        Task validation = tacheDeValidation(id);
        assertThat(validation).as("tâche humaine proposée au groupe gestionnaires").isNotNull();
        assertThat(validation.getName()).isEqualTo("Valider la commande");
        assertThat(variable(id, "commandeId")).isEqualTo(7L);
        assertThat(variable(id, "montantTotal")).isEqualTo("99.80 TND");

        taches.complete(validation.getId(), Map.of("approuvee", true));
        avancer(id);

        InOrder ordre = inOrder(unishop);
        ordre.verify(unishop).disponibilite(2, 2);
        ordre.verify(unishop).passerCommande("Dupont", "dupont@example.com", 2, 2);
        ordre.verify(unishop).changerStatut(7, "CONFIRMEE");
        ordre.verify(unishop).changerStatut(7, "EXPEDIEE");
        assertThat(termineSur(id, "EndEvent_Expediee")).isTrue();
        assertThat(variable(id, "statut")).isEqualTo("EXPEDIEE");
    }

    @Test
    @DisplayName("Stock insuffisant : la commande n'est jamais créée")
    void stockInsuffisant() {
        when(unishop.produit(2)).thenReturn(SOURIS);
        when(unishop.disponibilite(2, 500)).thenReturn(new Disponibilite(2, 500, 40, false));

        String id = demarrer(500);
        avancer(id);

        assertThat(termineSur(id, "EndEvent_StockInsuffisant")).isTrue();
        verify(unishop, never()).passerCommande(anyString(), anyString(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("Rejet par le gestionnaire : la commande est annulée (compensation)")
    void rejetParLeGestionnaire() {
        produitEnStock();
        String id = demarrer(2);
        avancer(id);

        taches.complete(tacheDeValidation(id).getId(), Map.of("approuvee", false));
        avancer(id);

        verify(unishop).changerStatut(7, "ANNULEE");
        verify(unishop, never()).changerStatut(7, "CONFIRMEE");
        assertThat(termineSur(id, "EndEvent_Annulee")).isTrue();
    }

    @Test
    @DisplayName("Erreur métier du service (409) : capturée par l'événement d'erreur BPMN")
    void conflitLorsDeLEnregistrement() {
        when(unishop.produit(2)).thenReturn(SOURIS);
        when(unishop.disponibilite(2, 2)).thenReturn(new Disponibilite(2, 2, 40, true));
        when(unishop.passerCommande(anyString(), anyString(), anyInt(), anyInt()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.CONFLICT, "Conflict", HttpHeaders.EMPTY,
                        "{}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        String id = demarrer(2);
        avancer(id);

        assertThat(termineSur(id, "EndEvent_RefuseeService")).isTrue();
        assertThat(variable(id, "codeErreur")).isEqualTo("CONFLIT_METIER");
    }

    @Test
    @DisplayName("Produit inconnu (404) : refus par le service, aucune tâche humaine créée")
    void produitInconnu() {
        when(unishop.produit(2)).thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found",
                HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8));

        String id = demarrer(1);
        avancer(id);

        assertThat(termineSur(id, "EndEvent_RefuseeService")).isTrue();
        assertThat(variable(id, "codeErreur")).isEqualTo("RESSOURCE_INTROUVABLE");
        assertThat(taches.createTaskQuery().processInstanceId(id).count()).isZero();
    }
}
