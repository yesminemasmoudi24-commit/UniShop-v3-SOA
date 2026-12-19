package tn.unishop.soa.delegate;

import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import tn.unishop.soa.client.UniShopClient;

/**
 * Tâche de service « Vérifier la disponibilité ».
 * Services consommés : GET /api/produits/{id} et GET /api/produits/{id}/disponibilite.
 * Variables produites : produitNom, prixUnitaire, stock, disponible.
 */
@Component("verifierDisponibiliteDelegate")
public class VerifierDisponibiliteDelegate implements JavaDelegate {

    private final UniShopClient unishop;

    public VerifierDisponibiliteDelegate(UniShopClient unishop) {
        this.unishop = unishop;
    }

    @Override
    public void execute(DelegateExecution execution) {
        int produitId = ErreursService.entier(execution, "produitId");
        int quantite = ErreursService.entier(execution, "quantite");
        try {
            UniShopClient.Produit produit = unishop.produit(produitId);
            UniShopClient.Disponibilite dispo = unishop.disponibilite(produitId, quantite);

            execution.setVariable("produitNom", produit.nom());
            execution.setVariable("prixUnitaire", produit.prix().toPlainString());
            execution.setVariable("stock", (long) dispo.stock());
            execution.setVariable("disponible", dispo.disponible());
        } catch (HttpClientErrorException e) {
            throw ErreursService.versErreurBpmn(e);
        }
    }
}
