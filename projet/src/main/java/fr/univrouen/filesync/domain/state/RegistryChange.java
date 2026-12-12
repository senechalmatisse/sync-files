package fr.univrouen.filesync.domain.state;

import java.util.List;
import java.util.Objects;

/**
 * Effet d'une action réussie sur le registre. Les changements sont rassemblés pendant
 * l'exécution du plan, puis appliqués en une seule fois à la fin du sync :
 * une action en échec ne modifie pas le registre.
 */
public sealed interface RegistryChange {

    /**
     * Rend le chemin concerné.
     *
     * @return le chemin concerné
     */
    RelativePath path();

    /**
     * Ajoute ou remplace l'entrée d'un chemin.
     *
     * @param entry la nouvelle entrée
     */
    record Put(RegistryEntry entry) implements RegistryChange {

        /** Vérifie l'entrée. */
        public Put {
            Objects.requireNonNull(entry, "entry");
        }

        @Override
        public RelativePath path() {
            return entry.path();
        }
    }

    /**
     * Retire l'entrée d'un chemin, s'il en a une.
     *
     * @param path le chemin à oublier
     */
    record Remove(RelativePath path) implements RegistryChange {

        /** Vérifie le chemin. */
        public Remove {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Plusieurs changements, appliqués dans l'ordre : l'effet d'une action qui touche
     * plusieurs chemins, comme la conservation des deux versions d'un conflit.
     *
     * @param changes les changements, au moins un ; le premier porte le chemin principal
     */
    record Batch(List<RegistryChange> changes) implements RegistryChange {

        /** Vérifie et fige la liste. */
        public Batch {
            changes = List.copyOf(changes);
            if (changes.isEmpty()) {
                throw new IllegalArgumentException("Un lot de changements en contient au moins un");
            }
        }

        /** @return le chemin principal, celui du premier changement */
        @Override
        public RelativePath path() {
            return changes.get(0).path();
        }
    }
}
