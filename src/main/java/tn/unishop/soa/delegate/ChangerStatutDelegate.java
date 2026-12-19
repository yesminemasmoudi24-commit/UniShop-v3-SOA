package tn.unishop.soa.delegate;

import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import tn.unishop.soa.client.UniShopClient;

/**
 * Tâches de service « Confirmer », « Expédier » et « Annuler la commande ».
 * Un seul délégué réutilisable : le statut visé est passé par le BPMN en paramètre
 * d'entrée « statutCible » (camunda:inputParameter). Service consommé :
 * PATCH /api/commandes/{id}/statut. L'annulation remet le stock à jour côté UniShop.
 */
@Component("changerStatutDelegate")
public class ChangerStatutDelegate implements JavaDelegate {

    private final UniShopClient unishop;

    public ChangerStatutDelegate(UniShopClient unishop) {
        this.unishop = unishop;
    }

    @Override
    public void execute(DelegateExecution execution) {
        Object cible = execution.getVariableLocal("statutCible");
        if (cible == null) {
            throw new BpmnError("DONNEES_INVALIDES", "Paramètre d'entrée statutCible manquant dans le BPMN.");
        }
        int commandeId = ErreursService.entier(execution, "commandeId");
        try {
            UniShopClient.Commande commande = unishop.changerStatut(commandeId, cible.toString());
            execution.setVariable("statut", commande.statut());
        } catch (HttpClientErrorException e) {
            throw ErreursService.versErreurBpmn(e);
        }
    }
}
