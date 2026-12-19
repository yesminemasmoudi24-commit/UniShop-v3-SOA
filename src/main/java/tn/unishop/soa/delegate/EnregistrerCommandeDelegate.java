package tn.unishop.soa.delegate;

import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import tn.unishop.soa.client.UniShopClient;

/**
 * Tâche de service « Enregistrer la commande ».
 * Service consommé : POST /api/commandes (le stock est réservé par UniShop dans sa transaction).
 * Variables produites : commandeId, montantTotal, statut.
 * Un 409 (le stock a changé depuis la vérification) devient l'erreur BPMN CONFLIT_METIER.
 */
@Component("enregistrerCommandeDelegate")
public class EnregistrerCommandeDelegate implements JavaDelegate {

    private final UniShopClient unishop;

    public EnregistrerCommandeDelegate(UniShopClient unishop) {
        this.unishop = unishop;
    }

    @Override
    public void execute(DelegateExecution execution) {
        String nom = (String) execution.getVariable("nom");
        String email = (String) execution.getVariable("email");
        int produitId = ErreursService.entier(execution, "produitId");
        int quantite = ErreursService.entier(execution, "quantite");
        try {
            UniShopClient.Commande commande = unishop.passerCommande(nom, email, produitId, quantite);

            execution.setVariable("commandeId", commande.id().longValue());
            execution.setVariable("montantTotal", commande.montantTotal().toPlainString() + " TND");
            execution.setVariable("statut", commande.statut());
        } catch (HttpClientErrorException e) {
            throw ErreursService.versErreurBpmn(e);
        }
    }
}
