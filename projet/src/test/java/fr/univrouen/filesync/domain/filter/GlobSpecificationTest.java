package fr.univrouen.filesync.domain.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Motifs d'exclusion glob, sans {@code java.nio.file}.
 */
@DisplayName("Exclusions glob")
class GlobSpecificationTest {

    static Stream<Arguments> cases() {
        return Stream.of(
                Arguments.of("*.tmp", "a.tmp", true),
                Arguments.of("*.tmp", "docs/sub/b.tmp", true),
                Arguments.of("*.tmp", "a.tmpx", false),
                Arguments.of("build", "build/out/x.bin", true),
                Arguments.of("build", "src/build", true),
                Arguments.of("build", "builder.txt", false),
                Arguments.of("docs/*.md", "docs/a.md", true),
                Arguments.of("docs/*.md", "docs/sub/a.md", false),
                Arguments.of("docs/*.md", "x/docs/a.md", false),
                Arguments.of("docs/**/*.md", "docs/a.md", true),
                Arguments.of("docs/**/*.md", "docs/x/y/a.md", true),
                Arguments.of("/racine.txt", "racine.txt", true),
                Arguments.of("/racine.txt", "x/racine.txt", false),
                Arguments.of("f?.txt", "f1.txt", true),
                Arguments.of("f?.txt", "f12.txt", false),
                Arguments.of("[!a]*.log", "b.log", true),
                Arguments.of("[!a]*.log", "a.log", false),
                Arguments.of("*.{jpg,png}", "photo.png", true),
                Arguments.of("*.{jpg,png}", "photo.gif", false),
                Arguments.of("a+b(1).txt", "a+b(1).txt", true),
                Arguments.of("\\*.txt", "*.txt", true),
                Arguments.of("\\*.txt", "a.txt", false));
    }

    @ParameterizedTest(name = "{0} sur {1} : {2}")
    @MethodSource("cases")
    @DisplayName("un motif exclut le chemin attendu, et son contenu")
    void globMatching(String glob, String path, boolean excluded) {
        assertEquals(excluded, GlobSpecification.of(List.of(glob)).isSatisfiedBy(RelativePath.of(path)));
    }

    @ParameterizedTest(name = "\"{0}\" est refusé")
    @ValueSource(strings = {"", "  ", "/", "[", "[]", "{a,b", "a}", "{a,{b}}", "fin\\"})
    @DisplayName("un motif vide ou mal formé est refusé")
    void invalidGlobs(String glob) {
        assertThrows(IllegalArgumentException.class, () -> GlobSpecification.of(List.of(glob)));
    }

    @Test
    @DisplayName("les spécifications se combinent")
    void specificationsCombine() {
        PathSpecification tmp = GlobSpecification.of(List.of("*.tmp"));
        PathSpecification docs = GlobSpecification.of(List.of("docs"));
        RelativePath path = RelativePath.of("docs/a.tmp");

        assertTrue(tmp.and(docs).isSatisfiedBy(path));
        assertFalse(tmp.and(docs).isSatisfiedBy(RelativePath.of("a.tmp")));
        assertTrue(tmp.or(docs).isSatisfiedBy(RelativePath.of("a.tmp")));
        assertFalse(tmp.not().isSatisfiedBy(path));
        assertFalse(PathSpecification.none().isSatisfiedBy(path));
    }
}
