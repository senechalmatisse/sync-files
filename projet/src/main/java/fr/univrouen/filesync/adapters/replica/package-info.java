/**
 * Types de côtés : une fabrique et un {@link fr.univrouen.filesync.domain.port.FileStore} par type
 * d'emplacement ({@code local} pour {@code file:}, {@code webdav} pour {@code http:} et {@code https:}),
 * choisis d'après l'URI du côté par {@link fr.univrouen.filesync.domain.port.ReplicaFactories}.
 */
package fr.univrouen.filesync.adapters.replica;
