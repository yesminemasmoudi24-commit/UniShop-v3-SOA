package tn.unishop.soa.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Consommateur des services Web UniShop (API REST de l'évaluation 2).
 * C'est le seul point de l'orchestrateur qui connaît les URL du fournisseur de services :
 * le processus BPMN, lui, ne manipule que des tâches métier.
 *
 * Les erreurs HTTP 4xx remontent sous forme de HttpClientErrorException (traduites en
 * erreurs BPMN par les délégués) ; une API injoignable lève ResourceAccessException
 * (le moteur crée alors un incident et réessaie).
 */
@Component
public class UniShopClient {

    private static final Logger LOG = LoggerFactory.getLogger(UniShopClient.class);

    private final RestClient http;

    public UniShopClient(RestClient.Builder builder, @Value("${unishop.api.url}") String urlApi) {
        this.http = builder.baseUrl(urlApi).build();
    }

    public record Produit(Integer id, String nom, BigDecimal prix, int stock) { }

    public record Disponibilite(Integer produitId, int quantiteDemandee, int stock, boolean disponible) { }

    public record Commande(Integer id, String statut, BigDecimal montantTotal) { }

    /** GET /api/produits/{id} */
    public Produit produit(int produitId) {
        LOG.info("[Orchestrateur] -> GET /api/produits/{}", produitId);
        return http.get().uri("/api/produits/{id}", produitId).retrieve().body(Produit.class);
    }

    /** GET /api/produits/{id}/disponibilite?quantite=n */
    public Disponibilite disponibilite(int produitId, int quantite) {
        LOG.info("[Orchestrateur] -> GET /api/produits/{}/disponibilite?quantite={}", produitId, quantite);
        return http.get().uri("/api/produits/{id}/disponibilite?quantite={q}", produitId, quantite)
                .retrieve().body(Disponibilite.class);
    }

    /** POST /api/commandes */
    public Commande passerCommande(String nom, String email, int produitId, int quantite) {
        LOG.info("[Orchestrateur] -> POST /api/commandes (produit {}, quantité {})", produitId, quantite);
        Map<String, Object> corps = Map.of(
                "nom", nom,
                "email", email,
                "lignes", List.of(Map.of("produitId", produitId, "quantite", quantite)));
        return http.post().uri("/api/commandes").contentType(MediaType.APPLICATION_JSON).body(corps)
                .retrieve().body(Commande.class);
    }

    /** PATCH /api/commandes/{id}/statut */
    public Commande changerStatut(int commandeId, String statut) {
        LOG.info("[Orchestrateur] -> PATCH /api/commandes/{}/statut {}", commandeId, statut);
        return http.patch().uri("/api/commandes/{id}/statut", commandeId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("statut", statut)).retrieve().body(Commande.class);
    }
}
