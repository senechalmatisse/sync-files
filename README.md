# 🗂️ FileSync – Outil Java de synchronisation de fichiers

## 📌 Présentation

**FileSync** est un outil léger de synchronisation de fichiers développé en Java. Inspiré d’outils tels que `rsync` ou `Unison`, il permet d’unifier le contenu de deux répertoires en comparant **les dates de dernière modification** des fichiers. Ce projet s’inscrit dans un cadre académique, avec une attention portée à l’**architecture logicielle**, la **modularité**, et l’usage raisonné des **patrons de conception**.

L’outil se compose de **trois programmes** en ligne de commande, comme le demande le sujet :

| Programme     | Responsabilité                                            |
| ------------- | --------------------------------------------------------- |
| `new-profile` | Crée un profil de synchronisation entre deux répertoires. |
| `sync`        | Effectue la synchronisation bidirectionnelle.             |
| `syncstat`    | Affiche les informations d’un profil et de son registre.  |

Un quatrième programme, `filesync` (`fr.univrouen.filesync.bootstrap.FileSyncApp`), les regroupe sous un seul nom : `filesync sync monProfil` équivaut à `sync monProfil`.

- [Rapport d'architecture](rapport.pdf)
- [Javadoc de l'application](javadoc/index.html)
- [Sources du rapport et diagrammes](rapport/)

---
## Sommaire

- [Comprendre la synchronisation à trois voies](#comprendre-la-synchronisation-à-trois-voies)
- [Déroulement d'une synchronisation](#déroulement-dune-synchronisation)
- [Fonctionnalités](#fonctionnalités)
- [Format du profil et du registre](#format-du-profil-et-du-registre)
- [Architecture logicielle](#architecture-logicielle)
- [Patrons de conception : problèmes et solutions](#patrons-de-conception--problèmes-et-solutions)
- [Principes de conception et sécurité](#principes-de-conception-et-sécurité)
- [Installation et compilation](#installation-et-compilation)
- [Utilisation](#utilisation)
- [Tests et qualité](#tests-et-qualité)
- [Structure du dépôt](#structure-du-dépôt)
- [Limites connues et compromis](#limites-connues-et-compromis)
- [Pistes de lecture](#pistes-de-lecture)

---
## Comprendre la synchronisation à trois voies

Une synchronisation bidirectionnelle ne peut pas se contenter de comparer A et B : elle doit aussi savoir ce qui était présent lors de la synchronisation précédente. FileSync conserve donc un **registre** qui décrit, pour chaque chemin, l'état connu sur chacun des côtés.

Pour un chemin donné, le moteur compare les métadonnées actuelles de A et de B aux dates mémorisées dans le registre. Il attribue à chaque côté l'un des trois symboles suivants :

| Symbole | Signification |
| --- | --- |
| `+` | L'élément a changé depuis le dernier état enregistré. |
| `=` | L'élément correspond à l'état enregistré. |
| `⊥` | L'élément est absent de ce côté. |

La combinaison des deux symboles détermine la décision à prendre. La table ci-dessous reprend les neuf situations traitées par le moteur :

| État de A | État de B | Situation | Décision générale |
| :---: | :---: | --- | --- |
| `+` | `⊥` | Nouvel élément sur A | Copier A vers B. |
| `⊥` | `+` | Nouvel élément sur B | Copier B vers A. |
| `=` | `=` | Aucun changement | Ne rien faire. |
| `+` | `=` | Modification sur A | Propager A vers B. |
| `=` | `+` | Modification sur B | Propager B vers A. |
| `+` | `+` | Changements sur les deux côtés | Déclarer un conflit et appliquer la politique choisie. |
| `=` | `⊥` | Suppression sur B | Propager la suppression vers A. |
| `⊥` | `=` | Suppression sur A | Propager la suppression vers B. |
| `⊥` | `⊥` | Élément absent des deux côtés | Retirer son entrée du registre. |

Un cas supplémentaire est traité avant cette table : un fichier présent d'un côté face à un dossier de même chemin de l'autre côté ne peut pas être résolu par une simple copie. Il est donc traité comme un conflit de type.

**Point important :** comme la détection repose sur les dates de modification, une modification du contenu qui ne change pas la date n'est pas détectée. C'est un choix du sujet, conservé dans l'implémentation.

---

## 🚀 Exécution

### 🧰 Prérequis

- **JDK 25 LTS** : le build s’arrête avec un message clair sur un autre JDK.
- **Maven** : fourni par le Maven Wrapper du projet (Maven 3.10.2). Un Maven 3.9 ou plus installé convient aussi.

### 📦 Maven Wrapper (une seule fois)

Le dépôt contient la configuration du wrapper (`projet/.mvn/wrapper/maven-wrapper.properties`) mais pas encore ses lanceurs `mvnw` et `mvnw.cmd`. Pour les générer, avec un Maven 3.9 ou plus déjà installé, puis les ajouter au dépôt :

```console
cd projet
mvn -N org.apache.maven.plugins:maven-wrapper-plugin:3.3.4:wrapper -Dmaven=3.10.2
```

Ensuite, `./mvnw` télécharge Maven 3.10.2 au premier appel et l’utilise : `./mvnw verify` sous
Linux, macOS ou Git Bash, `.\mvnw.cmd verify` dans PowerShell (qui ne lance pas un programme du dossier courant sans le `.\` devant). Sans phase ni goal, Maven ne fait rien et le dit.

### 🛠️ Compilation et tests

```console
cd projet
./mvnw verify
```

`verify` compile, lance tous les tests, produit le rapport de couverture (`target/site/jacoco/index.html`) et la Javadoc, elle aussi sous `target/`. Le build échoue si les
tests couvrent moins de 80 % des lignes (règle JaCoCo ; 92,5 %) ou si la Javadoc produit le moindre avertissement de `doclint`. `./mvnw package` produit `target/sync-tool-1.0.jar`.

Les profils sont rangés dans le dossier désigné par la variable `FILESYNC_HOME` (créé au besoin),
ou à défaut dans le répertoire courant : un fichier `<nom>.sync` par profil, registre compris. Pour taper les commandes plus court, un alias suffit :

```console
cd projet
export FILESYNC_HOME="$HOME/.filesync"
alias filesync="java -cp $PWD/target/classes fr.univrouen.filesync.bootstrap.FileSyncApp"
filesync --help
```

Les commandes ci-dessous s’écrivent indifféremment `filesync new-profile …` ou `java -cp target/classes fr.univrouen.filesync.bootstrap.NewProfileApp …` (de même `SyncApp` et
`SyncStatApp`).

### 📂 Création d’un profil

```console
filesync new-profile [--exclude <motif>]... [--on-conflict <règle>] [--force] monProfil /chemin/vers/A /chemin/vers/B
```

| Option | Effet |
| --- | --- |
| `--exclude <motif>` | exclut les chemins qui correspondent à ce motif glob (`*.tmp`, `/build`…) ; répétable |
| `--on-conflict <règle>` | règle des conflits de ce profil : `ask` (question, par défaut), `newest`, `keep-both`, `prefer-a`, `prefer-b`, `skip` |
| `--force` | remplace un profil existant : son registre repart vide |

Un chemin relatif part du répertoire courant. Les deux dossiers doivent exister et ne pas être
imbriqués. Sans `--force`, un profil existant n’est jamais écrasé : son registre ferait supprimer
des fichiers des nouveaux dossiers.

Un côté peut aussi être une collection WebDAV existante, désignée par son URL (encodée : `%20` pour une espace) :

```console
export FILESYNC_WEBDAV_USER=alice
read -rs FILESYNC_WEBDAV_PASSWORD && export FILESYNC_WEBDAV_PASSWORD
filesync new-profile notes ~/notes https://cloud.example.org/remote.php/dav/files/alice/notes/
```

| Point | Comportement |
| --- | --- |
| Identifiants | `FILESYNC_WEBDAV_USER` et `FILESYNC_WEBDAV_PASSWORD`, envoyés dès la première requête ; sans eux, dans un terminal, invite masquée après un refus 401, une fois par serveur. Jamais dans `<nom>.sync` ni sur la ligne de commande, jamais envoyés en `http://` vers une autre machine que la machine locale |
| Écritures | `PUT` conditionnel (`If-Match`, `If-None-Match: *`) : un fichier modifié ou apparu sur le serveur depuis le parcours n’est jamais écrasé ; l’action échoue, le sync suivant voit le changement |
| Suppressions | un dossier non vide n’est jamais supprimé (en WebDAV, `DELETE` emporterait son contenu) ; un fichier l’est sous condition de son ETag |
| Dates | envoyées dans `X-OC-MTime` (Nextcloud, ownCloud) ; un serveur qui l’ignore date lui-même ce qu’il reçoit : le bilan le signale, le registre garde la date de chaque côté. Dates comparées à la seconde : une modification faite sur le serveur dans la même seconde que la dernière écriture n’est pas vue |
| Réseau | connexion abandonnée après 10 s, échange sans le moindre octet après 60 s ; une coupure ou une réponse 408, 429, 502, 503 ou 504 est reprise jusqu’à 3 fois, après 1 puis 2 s ; certificats HTTPS vérifiés par le JDK ; redirections jamais suivies |

### 🔁 Synchronisation des dossiers

```console
filesync sync [options] monProfil
```

| Option | Effet |
| --- | --- |
| `--dry-run` | affiche le plan sans rien modifier ; aucune question, le registre n’est pas enregistré |
| `--backup` | garde chaque version remplacée ou supprimée dans `.filesync-backup/<date>/`, du même côté ; ce dossier n’est jamais synchronisé |
| `--force` | passe outre le garde-fou : un côté vide alors que le registre ne l’est pas |
| `--on-conflict <règle>` | pour ce sync, remplace la règle du profil ; `keep-both` : la version la plus récente garde le nom, l’autre devient `nom (conflit B 2026-12-10).ext`, des deux côtés |

Toutes les questions sont posées avant la première écriture ; Entrée laisse le conflit en place.
Sans terminal (entrée fermée), les conflits restent en place et le reste est synchronisé.

### 📊 Affichage de l’état

```console
filesync syncstat [--format text|json] monProfil
```

En texte : les deux côtés, les exclusions, la règle de conflit, la date du dernier sync et chaque
entrée du registre avec sa date de chaque côté. En JSON, pour un script :

```json
{
  "format": 1,
  "profile": "monProfil",
  "sides": {
    "A": "file:///home/alice/A/",
    "B": "file:///home/alice/B/"
  },
  "exclusions": ["*.tmp"],
  "onConflict": "ask",
  "lastSync": "2026-12-10T12:00:00Z",
  "entries": [
    {"path": "docs", "type": "directory"},
    {"path": "docs/notes.txt", "type": "file", "dateA": "2026-12-01T10:00:00Z", "dateB": "2026-12-01T10:00:00Z"}
  ]
}
```

Les dates sont en UTC ; `lastSync` vaut `null` avant le premier sync. La sortie JSON est en ASCII
pur (accents échappés), donc lisible quel que soit l’encodage de la console.

### Options communes et codes retour

| Option | Effet |
| --- | --- |
| `-h`, `--help` | aide de la sous-commande (ou liste des sous-commandes pour `filesync`) ; rien n’est lancé |
| `-q`, `--quiet` | n’affiche que les erreurs et les questions de conflit |
| `-v`, `--verbose` | détaille le contenu de chaque côté, la taille du plan et chaque opération ; pile d’appels d’une erreur imprévue |
| `--` | termine les options : un nom qui commence par un tiret reste un argument |

| Code retour | Signification |
| --- | --- |
| 0 | réussi : profil enregistré, tout est synchronisé, état affiché, aide affichée |
| 1 | saisie invalide : arguments, profil inconnu ou déjà existant, dossier absent, nom de profil invalide |
| 2 | échec : une action a échoué, le garde-fou a refusé, un fichier n’a pu être lu ou écrit, un serveur est resté injoignable, erreur imprévue |
| 3 | des conflits restent non résolus ; le reste est synchronisé |

---

## 🧪 Tests

```console
./mvnw test                                   # tous les tests
./mvnw test -DexcludedGroups=acceptance       # sans les scénarios, plus rapide
./mvnw test -Dgroups=acceptance               # seulement les scénarios
./mvnw test -Dgroups=integration              # seulement les tests sur de vrais dossiers
./mvnw test -Dgroups=webdav                   # seulement les tests du côté WebDAV
```

### Échecs attendus

Un test annoté `@KnownDefect(value = "<constat>", fixedBy = "<lot>")` décrit le comportement attendu mais échoue tant que l’anomalie existe. Il est alors rapporté comme **ignoré**, avec un message `Anomalie connue <constat> (<lot>) : …`, et le build reste vert. Quand une correction le fait passer, il **échoue** en demandant de retirer l’annotation : il devient un test de non-régression.

Il n’en reste plus aucun : S12 et S13 (constat SOL-02), les derniers, passent depuis le lot 5. Tous
les scénarios et toutes les règles d’architecture passent ; le mécanisme reste pour les anomalies à
venir.

### Recette en ligne de commande

`scripts/fsynxte01.sh` joue les mêmes scénarios depuis le shell, sans Maven :

```console
cd projet
scripts/fsynxte01.sh target/classes [dossier-de-travail]
```

S12 et S13 ne tournent que si `FSYN_WEBDAV_URL` désigne une collection WebDAV existante
(identifiants éventuels dans `FILESYNC_WEBDAV_USER` et `FILESYNC_WEBDAV_PASSWORD`). Sans serveur
WebDAV sous la main, le serveur de test se lance seul :

```console
java src/test/java/fr/univrouen/filesync/testsupport/WebDavTestServer.java /tmp/dav 8765
FSYN_WEBDAV_URL=http://127.0.0.1:8765/ scripts/fsynxte01.sh target/classes
```

---

## 📚 Format XML et validation : `<nom>.sync`

Le sujet demande un fichier unique par profil. Profil et registre sont rangés dans `<nom>.sync`, dans le dossier désigné par `FILESYNC_HOME`, ou à défaut dans le répertoire courant. Recréer un profil repart donc d’un registre vide, par construction.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE sync SYSTEM "sync.dtd">
<sync version="2">
  <profile on-conflict="ask">
    <name>monProfil</name>
    <side id="A">file:///home/alice/A/</side>
    <side id="B">file:///home/alice/B/</side>
    <exclude>*.tmp</exclude>
  </profile>
  <registry last-sync="2026-12-09T18:59:47Z">
    <entry type="directory">docs</entry>
    <entry date-a="2026-12-01T10:00:00Z" date-b="2026-12-01T10:00:00.123456789Z">docs/notes.txt</entry>
  </registry>
</sync>
```

- Une date par côté, en ISO 8601 et en UTC : le registre retient la date de l’original et celle   obtenue sur la copie, qui peut être tronquée (à la seconde en WebDAV).
- `sync.dtd` est servie depuis le classpath, sans copie à côté du fichier. Un fichier sans ce   `DOCTYPE`, avec un autre, ou qui déclare quoi que ce soit dans son `DOCTYPE` (entités comprises)
  est refusé avant toute lecture ; un fichier invalide l’est avec sa ligne et la cause.
- L’écriture passe par un fichier temporaire du même dossier, forcé sur le disque puis mis en   place d’un seul geste : une coupure laisse l’ancien fichier ou le nouveau, jamais un fichier   tronqué. La création refuse un nom déjà pris, même si un autre processus le crée au même moment.
- Un nom de fichier qui contient un caractère de contrôle (saut de ligne, échappement…) n’est pas synchronisable : le parcours s’arrête en le citant, pour qu’on le renomme.

Vérification à la main, la DTD étant dans `src/main/resources/fr/univrouen/filesync/adapters/storage/` :

```console
xmllint --noout --valid --path src/main/resources/fr/univrouen/filesync/adapters/storage monProfil.sync
```

---

## 🧠 Architecture logicielle

Architecture hexagonale : toutes les dépendances pointent vers le domaine. Le domaine ne dépend que de lui-même et ne fait aucune entrée-sortie ; l’application ne dépend que du domaine ; les adaptateurs implémentent ses ports ou l’appellent ; seule la racine de composition connaît tout.


flowchart TB

    subgraph BOOT["bootstrap : racine de composition et programmes"]
        direction TB
        boot["bootstrap<br/>assemble tout"]
    end

    subgraph ADAPTERS["adapters : ce qui touche au monde extérieur"]
        direction TB
        subgraph A1[" "]
            direction LR
            cli["cli<br/>routeur, contrôleurs"]
            view["view<br/>vues"]
            console["console<br/>questions"]
            local["replica.local<br/>dossier local"]
        end
        subgraph A2[" "]
            direction LR
            webdav["replica.webdav<br/>WebDAV"]
            storage["storage<br/>&lt;nom&gt;.sync"]
            xml["xml<br/>XML durci"]
        end
    end

    subgraph APPLICATION["application : cas d'usage, aucune entrée-sortie"]
        direction TB
        subgraph AP1[" "]
            direction LR
            app["application<br/>SyncFacade"]
            usecase["usecase<br/>cas d'usage"]
            execution["execution<br/>exécution du plan"]
        end
        subgraph AP2[" "]
            direction LR
            conflict["conflict<br/>conflits"]
            event["event<br/>événements"]
            store["store<br/>enveloppes"]
        end
    end

    subgraph DOMAIN["domain : règles du sujet, aucune dépendance sortante"]
        direction TB
        subgraph D1[" "]
            direction LR
            state["state<br/>état"]
            tree["tree<br/>arborescences"]
            change["change<br/>+, =, ⊥"]
            filter["filter<br/>exclusions"]
            profile["profile<br/>profil"]
        end
        subgraph D2[" "]
            direction LR
            port["port<br/>ports"]
            action["action<br/>actions"]
            rule["rule<br/>table de décision"]
            plan["plan<br/>plan"]
        end
    end

    BOOT -->|assemble| ADAPTERS
    ADAPTERS -->|dépend de| APPLICATION
    APPLICATION -->|dépend de| DOMAIN

    style BOOT fill:#ffffff,stroke:#888888,stroke-width:1.5px
    style ADAPTERS fill:#ffffff,stroke:#888888,stroke-width:1.5px
    style APPLICATION fill:#ffffff,stroke:#888888,stroke-width:1.5px
    style DOMAIN fill:#ffffff,stroke:#888888,stroke-width:1.5px

    classDef package fill:#f8f6f0,stroke:#333333,color:#222222,stroke-width:1px
    class boot,cli,view,console,local,webdav,storage,xml,app,usecase,execution,conflict,event,store,state,tree,change,filter,profile,port,action,rule,plan package

### Patrons de conception

Dans le domaine (`fr.univrouen.filesync.domain`) :

| Patron                        | Description de conception                                                                                                                                                                                                |
| ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **Value Object**              | `RelativePath`, `FileMetadata`, `RegistryEntry`, `SideLocation`, `ProfileName` : immuables, validés à la construction.                                                                                                   |
| **Builder**                   | `Profile.builder()` signale toutes les erreurs d’un coup, sans Director.                                                                                                                                                 |
| **Composite et Visitor**      | `FileNode`, `FileEntry`, `DirectoryEntry` ; `SnapshotVisitor` et `StatisticsVisitor` (contenu de chaque côté, affiché par `--verbose`). Les changements du registre forment aussi un Composite (`RegistryChange.Batch`). |
| **Specification**             | Exclusions par motifs glob, combinables avec `and`, `or`, `not`.                                                                                                                                                         |
| **Strategy**                  | Comparaison des dates à la milliseconde ou à la seconde (WebDAV), choisie par côté.                                                                                                                                      |
| **Chain of Responsibility**   | Une règle par ligne de la table du sujet (`DecisionTable`), précédée de `TypeMismatchRule`.                                                                                                                              |
| **Command, macro-commande**   | Les actions du plan (`CopyFile`, `DeleteFile`…) s’exécutent sur deux `FileStore` et rendent le changement à appliquer au registre ; `KeepBothVersions` enchaîne trois écritures, la version écartée d’abord.             |
| **Ports et Abstract Factory** | `FileStore`, `ReplicaFactory` et `ProfileRepository` ; `ReplicaFactories` choisit la fabrique d’après l’URI du côté.                                                                                                     |
Dans l’application (`fr.univrouen.filesync.application`) :

| Patron          | Description de conception                                                                                                                                                                                                                                                                                           |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Facade**      | ``SyncFacade` offre les trois cas d’usage aux contrôleurs.                                                                                                                                                                                                                                                          |
| **Strategy**    | une stratégie par règle de conflit (`NewestWins`, `KeepBoth`, `PreferSide`, `SkipConflicts`, et la question posée en console) ; `PlanExecutor` les appelle toutes avant la première écriture.                                                                                                                       |
| **Observer**    | `PlanExecutor` et le journal des côtés publient chaque étape (`SyncEvent`) ; `SyncReport` compte, `ConsoleProgressView` affiche.                                                                                                                                                                                    |
| **Null Object** | `SilentListener` (sync avec `--quiet`), `Registry.empty()`.                                                                                                                                                                                                                                                         |
| **Decorator**   | `BackupFileStore` copie une version avant de la remplacer, `LoggingFileStore` publie chaque opération et signale une date non gardée, `RetryingFileStore` reprend une opération qui échoue pour une raison passagère (`TransientStoreException`, selon une `RetryPolicy`) ; ils s’empilent sur n’importe quel côté. |
| **Proxy**       | `DryRunFileStore` lit le vrai côté mais n’y écrit rien : la simulation suit exactement le chemin d’un vrai sync.                                                                                                                                                                                                    |
Dans les adaptateurs (`fr.univrouen.filesync.adapters`) et l’amorçage :

| Patron                                    | Description de conception                                                                                                                                                                                                                                                                                                                 |
| ----------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **MVC-R**                                 | `CliRouter` lit les options communes et choisit la sous-commande ; chaque contrôleur (`NewProfileController`, `SyncController`, `StatusController`) lit ses arguments, appelle la façade et rend un code retour ; les vues (`ConsoleProgressView`, `TextCreationView`, `TextStatusView`, `JsonStatusView`) reçoivent leur flux de sortie. |
| **Strategy et Null Object pour les vues** | `syncstat --format` choisit une `StatusView` ; `--quiet` branche `StatusView.SILENT` et `CreationView.SILENT`.                                                                                                                                                                                                                            |
| **Factory Method**                        | Chaque `Route` porte la fabrique de son contrôleur, que le routeur appelle avec les options communes lues.                                                                                                                                                                                                                                |
| **Adapter**                               | `LocalFileStore` traduit le port `FileStore` vers `java.nio.file`, sans suivre de lien symbolique ; `WebDavFileStore` le traduit en requêtes WebDAV (`PROPFIND`, `GET`, `PUT` et `DELETE` conditionnels, `MKCOL`) envoyées par le client HTTP du JDK.                                                                                     |
| **Abstract Factory concrète**             | `WebDavReplicaFactory` ouvre une collection `http(s):` et partage entre ses côtés un client, ses connexions et les identifiants obtenus ; `LocalReplicaFactory` ouvre un dossier `file:`.                                                                                                                                                 |
| **Template Method**                       | `AbstractFileRepository` fixe l’écriture atomique ; `SyncFileRepository` ne fournit que le nom du fichier et le format.                                                                                                                                                                                                                   |
| **Repository**                            | `SyncFileRepository` range chaque profil, registre compris, dans son fichier `.sync`.                                                                                                                                                                                                                                                     |
| **Composition Root**                      | `CompositionRoot` est le seul endroit qui assemble les classes concrètes et touche à `System.in`, `System.out`, `System.err` et `System.exit`.<br>                                                                                                                                                                                        |
### Respect des principes S.O.L.I.D

| Principe | Application |
| --- | --- |
| SRP (Responsabilité unique) | le planificateur décide, les actions agissent, l’exécuteur enchaîne, les vues affichent, les contrôleurs traduisent la ligne de commande : chacun change pour une seule raison |
| OCP (Ouvert/fermé) | un type de côté s’ajoute par une `ReplicaFactory` (le côté WebDAV n’a modifié ni le planificateur ni ses règles), une règle de conflit par une stratégie, un format de sortie par une `StatusView`, une sous-commande par une `Route`, sans toucher au reste |
| LSP (Substitution de Liskov) | le même test de contrat passe sur chaque `FileStore` (en mémoire, dossier local, collection WebDAV, et côté enveloppé par le journal, la sauvegarde ou la reprise) et sur chaque `ProfileRepository` ; seule la simulation s’en écarte, par définition : elle n’écrit rien |
| ISP (Séparation des interfaces) | ports courts et ciblés : `FileStore` (cinq opérations), `ProfileRepository`, `SyncListener` (une méthode), `ConflictResolutionStrategy`, `Controller` |
| DIP (Inversion des dépendances) | le domaine définit ses ports, les adaptateurs les implémentent ; tout est injecté par constructeur depuis la racine de composition, sans Singleton à état |

Les règles ArchUnit vérifient ces dépendances à chaque build.
