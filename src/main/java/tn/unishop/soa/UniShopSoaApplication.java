package tn.unishop.soa;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Orchestrateur BPMN de UniShop.
 * Le moteur Camunda 7 est embarqué ; les processus de src/main/resources/*.bpmn
 * sont déployés automatiquement au démarrage.
 */
@SpringBootApplication
public class UniShopSoaApplication {
    public static void main(String[] args) {
        SpringApplication.run(UniShopSoaApplication.class, args);
    }
}
