package tn.unishop.soa.delegate;

import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Map;

/**
 * Traduction des réponses d'erreur des services Web en erreurs BPMN.
 *
 * Une erreur MÉTIER (4xx : produit inconnu, stock insuffisant, données invalides) devient une
 * BpmnError : le processus la capture par un événement d'erreur et suit un chemin alternatif.
 * Une erreur TECHNIQUE (API injoignable, 5xx) n'est pas traduite : le moteur réessaie
 * la tâche puis crée un incident visible dans Cockpit.
 */
final class ErreursService {

    private ErreursService() { }

    static BpmnError versErreurBpmn(HttpClientErrorException e) {
        String code = switch (e.getStatusCode().value()) {
            case 400 -> "DONNEES_INVALIDES";
            case 404 -> "RESSOURCE_INTROUVABLE";
            case 409 -> "CONFLIT_METIER";
            default -> "ERREUR_CLIENT_" + e.getStatusCode().value();
        };
        return new BpmnError(code, message(e));
    }

    private static String message(HttpClientErrorException e) {
        try {
            Map<?, ?> corps = e.getResponseBodyAs(Map.class);
            if (corps != null && corps.get("message") != null) {
                Object details = corps.get("details");
                return corps.get("message") + (details != null ? " " + details : "");
            }
        } catch (RuntimeException ignoree) {
            // corps non JSON : on garde le message HTTP
        }
        return e.getStatusText();
    }

    /** Les formulaires Camunda produisent des Long ; l'API attend des int. */
    static int entier(DelegateExecution execution, String variable) {
        Object valeur = execution.getVariable(variable);
        if (!(valeur instanceof Number nombre)) {
            throw new BpmnError("DONNEES_INVALIDES", "Variable « " + variable + " » absente ou non numérique.");
        }
        return nombre.intValue();
    }
}
