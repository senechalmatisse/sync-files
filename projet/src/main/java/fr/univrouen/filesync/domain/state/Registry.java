package fr.univrouen.filesync.domain.state;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Registre d'un profil : l'état de chaque chemin au dernier sync réussi, base de la comparaison
 * à trois voies (A, B et registre) qu'exige le sujet.
 *
 * <p>Immuable : {@link #apply(RegistryChange)} et {@link #applyAll(Collection)} rendent un
 * nouveau registre. {@link #empty()} sert d'objet nul pour un profil jamais synchronisé.</p>
 */
public final class Registry {

    private static final Registry EMPTY = new Registry(new TreeMap<>(), null);

    private final SortedMap<RelativePath, RegistryEntry> entries;
    private final Instant lastSync;

    private Registry(SortedMap<RelativePath, RegistryEntry> entries, Instant lastSync) {
        this.entries = Collections.unmodifiableSortedMap(entries);
        this.lastSync = lastSync;
    }

    /**
     * Rend le registre d'un profil jamais synchronisé.
     *
     * @return le registre d'un profil jamais synchronisé
     */
    public static Registry empty() {
        return EMPTY;
    }

    /**
     * Crée un registre.
     *
     * @param entries  les entrées, un chemin au plus une fois
     * @param lastSync date du dernier sync, ou {@code null} si aucun
     * @return le registre
     * @throws IllegalArgumentException si un chemin apparaît deux fois
     */
    public static Registry of(Collection<RegistryEntry> entries, Instant lastSync) {
        TreeMap<RelativePath, RegistryEntry> byPath = new TreeMap<>();
        for (RegistryEntry entry : entries) {
            if (byPath.put(entry.path(), entry) != null) {
                throw new IllegalArgumentException("Chemin en double dans le registre : " + entry.path());
            }
        }
        return new Registry(byPath, lastSync);
    }

    /**
     * Rend l'entrée d'un chemin, s'il est enregistré.
     *
     * @param path un chemin
     * @return l'entrée de ce chemin, vide s'il n'est pas dans le registre
     */
    public Optional<RegistryEntry> entry(RelativePath path) {
        return Optional.ofNullable(entries.get(path));
    }

    /**
     * Rend les entrées.
     *
     * @return les entrées, triées par chemin
     */
    public Collection<RegistryEntry> entries() {
        return entries.values();
    }

    /**
     * Rend les chemins enregistrés.
     *
     * @return les chemins enregistrés, triés
     */
    public Set<RelativePath> paths() {
        return entries.keySet();
    }

    /**
     * Rend le nombre d'entrées.
     *
     * @return le nombre d'entrées
     */
    public int size() {
        return entries.size();
    }

    /**
     * Indique si aucun chemin n'est enregistré.
     *
     * @return {@code true} si aucun chemin n'est enregistré
     */
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /**
     * Rend la date du dernier sync.
     *
     * @return la date du dernier sync, vide si le profil n'a jamais été synchronisé
     */
    public Optional<Instant> lastSync() {
        return Optional.ofNullable(lastSync);
    }

    /**
     * Rend le registre après un changement.
     *
     * @param change un changement
     * @return un nouveau registre qui tient compte du changement
     */
    public Registry apply(RegistryChange change) {
        return applyAll(Set.of(change));
    }

    /**
     * Rend le registre après plusieurs changements.
     *
     * @param changes des changements, appliqués dans l'ordre
     * @return un nouveau registre qui tient compte des changements
     */
    public Registry applyAll(Collection<? extends RegistryChange> changes) {
        TreeMap<RelativePath, RegistryEntry> copy = new TreeMap<>(entries);
        for (RegistryChange change : changes) {
            apply(copy, change);
        }
        return new Registry(copy, lastSync);
    }

    private static void apply(TreeMap<RelativePath, RegistryEntry> target, RegistryChange change) {
        switch (change) {
            case RegistryChange.Put put -> target.put(put.path(), put.entry());
            case RegistryChange.Remove remove -> target.remove(remove.path());
            case RegistryChange.Batch batch -> batch.changes().forEach(part -> apply(target, part));
        }
    }

    /**
     * Rend le registre daté d'un nouveau sync.
     *
     * @param instant date du sync qui vient de se terminer
     * @return un nouveau registre portant cette date
     */
    public Registry withLastSync(Instant instant) {
        return new Registry(new TreeMap<>(entries), Objects.requireNonNull(instant, "instant"));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Registry registry
                && entries.equals(registry.entries)
                && Objects.equals(lastSync, registry.lastSync);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entries, lastSync);
    }

    @Override
    public String toString() {
        return "Registry[" + entries.size() + " entrée(s), dernier sync " + lastSync + "]";
    }
}
