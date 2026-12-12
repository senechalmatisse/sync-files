/**
 * Côté WebDAV : une collection d'un serveur HTTP(S) qui parle WebDAV (RFC 4918), ouverte d'après
 * une URI {@code http:} ou {@code https:}.
 *
 * <p>Le client est celui du JDK ({@code java.net.http}) : HTTP/1.1, redirections jamais suivies,
 * certificats vérifiés par le magasin de confiance par défaut. Les identifiants viennent de
 * l'environnement ou, après un refus 401, d'une invite masquée ; l'en-tête {@code Authorization}
 * n'est jamais envoyé en clair à une autre machine que la machine locale. Une connexion qui ne
 * s'établit pas en 10 s, ou un échange sans le moindre octet pendant 60 s, sont abandonnés et
 * signalés comme échecs passagers, que le cœur recommence.</p>
 */
package fr.univrouen.filesync.adapters.replica.webdav;
