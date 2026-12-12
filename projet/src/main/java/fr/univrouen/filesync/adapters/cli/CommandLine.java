package fr.univrouen.filesync.adapters.cli;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Arguments d'une sous-commande, lus une fois pour tous les contrôleurs : options sans valeur
 * ({@code --force}), options à valeur ({@code --exclude *.tmp} ou {@code --exclude=*.tmp}) et
 * arguments positionnels. {@code --} termine les options : ce qui suit est positionnel, même s'il
 * commence par un tiret.
 */
final class CommandLine {

    private final Set<String> flags;
    private final Map<String, List<String>> values;
    private final List<String> positionals;

    private CommandLine(Set<String> flags, Map<String, List<String>> values, List<String> positionals) {
        this.flags = flags;
        this.values = values;
        this.positionals = positionals;
    }

    /**
     * @param arguments les arguments
     * @param flagNames les options sans valeur admises
     * @param valued    les options à valeur admises
     * @return les arguments lus
     * @throws UsageException pour une option inconnue, une valeur manquante ou en trop
     */
    static CommandLine parse(List<String> arguments, Set<String> flagNames, Set<String> valued) {
        Set<String> flags = new HashSet<>();
        Map<String, List<String>> values = new LinkedHashMap<>();
        List<String> positionals = new ArrayList<>();
        boolean optionsEnded = false;
        for (int i = 0; i < arguments.size(); i++) {
            String argument = arguments.get(i);
            if (optionsEnded || !argument.startsWith("-") || argument.equals("-")) {
                positionals.add(argument);
                continue;
            }
            if (argument.equals("--")) {
                optionsEnded = true;
                continue;
            }
            int equals = argument.indexOf('=');
            String name = equals < 0 ? argument : argument.substring(0, equals);
            if (flagNames.contains(name)) {
                if (equals >= 0) {
                    throw new UsageException("L'option " + name + " ne prend pas de valeur");
                }
                flags.add(name);
            } else if (valued.contains(name)) {
                String value;
                if (equals >= 0) {
                    value = argument.substring(equals + 1);
                } else if (i + 1 < arguments.size()) {
                    value = arguments.get(++i);
                } else {
                    throw new UsageException("L'option " + name + " attend une valeur");
                }
                values.computeIfAbsent(name, _ -> new ArrayList<>()).add(value);
            } else {
                throw new UsageException("Option inconnue : " + RelativePath.printable(argument));
            }
        }
        return new CommandLine(flags, values, positionals);
    }

    /**
     * @param flag une option sans valeur
     * @return {@code true} si elle est présente
     */
    boolean has(String flag) {
        return flags.contains(flag);
    }

    /**
     * @param option une option répétable
     * @return ses valeurs, dans l'ordre
     */
    List<String> all(String option) {
        return List.copyOf(values.getOrDefault(option, List.of()));
    }

    /**
     * @param option une option à valeur unique
     * @return sa valeur, si elle est présente
     * @throws UsageException si elle est donnée plusieurs fois
     */
    Optional<String> single(String option) {
        List<String> given = values.getOrDefault(option, List.of());
        if (given.size() > 1) {
            throw new UsageException("L'option " + option + " est donnée plusieurs fois");
        }
        return given.stream().findFirst();
    }

    /**
     * @param option une option à valeur unique qui désigne une règle de conflit
     * @return la règle, si l'option est présente
     * @throws UsageException si la règle est inconnue ou l'option donnée plusieurs fois
     */
    Optional<ConflictPolicy> conflictPolicy(String option) {
        return single(option).map(code -> {
            try {
                return ConflictPolicy.fromCode(code);
            } catch (IllegalArgumentException e) {
                throw new UsageException(e.getMessage());
            }
        });
    }

    /**
     * @param names les noms des arguments positionnels attendus, dans l'ordre
     * @return leurs valeurs, dans le même ordre
     * @throws UsageException s'il en manque ou s'il y en a trop
     */
    List<String> positionals(String... names) {
        if (positionals.size() < names.length) {
            String missing = names[positionals.size()];
            throw new UsageException(Character.toUpperCase(missing.charAt(0)) + missing.substring(1) + " manquant");
        }
        if (positionals.size() > names.length) {
            throw new UsageException("Argument inattendu : " + RelativePath.printable(positionals.get(names.length)));
        }
        return List.copyOf(positionals);
    }
}
