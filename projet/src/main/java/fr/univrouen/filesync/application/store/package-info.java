/**
 * Enveloppes d'un côté, toutes de type {@link fr.univrouen.filesync.domain.port.FileStore} : un
 * Proxy de simulation, qui interdit toute modification, et des Decorators qui ajoutent une
 * sauvegarde avant écrasement, un journal ou la reprise des échecs passagers, sans changer le côté enveloppé.
 */
package fr.univrouen.filesync.application.store;
