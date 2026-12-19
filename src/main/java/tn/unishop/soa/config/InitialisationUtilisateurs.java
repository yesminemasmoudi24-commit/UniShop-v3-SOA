package tn.unishop.soa.config;

import org.camunda.bpm.engine.IdentityService;
import org.camunda.bpm.engine.identity.Group;
import org.camunda.bpm.engine.identity.User;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Crée au démarrage le groupe « gestionnaires » et l'utilisateur john/john (comme dans le TP Camunda).
 * La tâche humaine « Valider la commande » est proposée à ce groupe dans Tasklist.
 * demo/demo (administrateur) est créé par la configuration camunda.bpm.admin-user.
 */
@Component
public class InitialisationUtilisateurs implements ApplicationRunner {

    public static final String GROUPE_GESTIONNAIRES = "gestionnaires";

    private final IdentityService identite;

    public InitialisationUtilisateurs(IdentityService identite) {
        this.identite = identite;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (identite.createGroupQuery().groupId(GROUPE_GESTIONNAIRES).count() == 0) {
            Group groupe = identite.newGroup(GROUPE_GESTIONNAIRES);
            groupe.setName("Gestionnaires des commandes");
            groupe.setType("WORKFLOW");
            identite.saveGroup(groupe);
        }
        creerUtilisateur("john", "John", "Gestionnaire");
        ajouterAuGroupe("john");
        ajouterAuGroupe("demo");
    }

    private void creerUtilisateur(String id, String prenom, String nom) {
        if (identite.createUserQuery().userId(id).count() == 0) {
            User u = identite.newUser(id);
            u.setFirstName(prenom);
            u.setLastName(nom);
            u.setPassword(id);
            u.setEmail(id + "@unishop.tn");
            identite.saveUser(u);
        }
    }

    private void ajouterAuGroupe(String utilisateur) {
        boolean existe = identite.createUserQuery().userId(utilisateur).count() > 0;
        boolean dejaMembre = identite.createUserQuery().userId(utilisateur).memberOfGroup(GROUPE_GESTIONNAIRES).count() > 0;
        if (existe && !dejaMembre) {
            identite.createMembership(utilisateur, GROUPE_GESTIONNAIRES);
        }
    }
}
