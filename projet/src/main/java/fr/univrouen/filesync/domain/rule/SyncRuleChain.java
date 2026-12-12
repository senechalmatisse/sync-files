package fr.univrouen.filesync.domain.rule;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * La chaîne de décision : demande à chaque règle, dans l'ordre, et rend la décision de la première
 * qui sait décider. Ajouter un cas, c'est ajouter une règle, sans modifier les autres.
 */
public final class SyncRuleChain implements SyncRule {

    private final List<SyncRule> rules;

    /**
     * Crée une chaîne de règles.
     *
     * @param rules les règles, dans l'ordre où elles sont consultées
     * @throws IllegalArgumentException si la liste est vide
     */
    public SyncRuleChain(List<? extends SyncRule> rules) {
        if (rules.isEmpty()) {
            throw new IllegalArgumentException("Une chaîne de décision a au moins une règle");
        }
        this.rules = List.copyOf(rules);
    }

    /**
     * Crée la chaîne standard.
     *
     * @return la chaîne standard : conflit fichier/dossier, puis les neuf lignes de la table
     */
    public static SyncRuleChain standard() {
        List<SyncRule> rules = new ArrayList<>();
        rules.add(TypeMismatchRule.INSTANCE);
        rules.addAll(List.of(DecisionTable.values()));
        return new SyncRuleChain(rules);
    }

    /**
     * Rend les règles, dans l'ordre.
     *
     * @return les règles, dans l'ordre
     */
    public List<SyncRule> rules() {
        return rules;
    }

    @Override
    public Optional<Decision> decide(Situation situation) {
        for (SyncRule rule : rules) {
            Optional<Decision> decision = rule.decide(situation);
            if (decision.isPresent()) {
                return decision;
            }
        }
        return Optional.empty();
    }
}
