# Introduction {#introduction}

FileSync synchronise deux arborescences de fichiers, appelées *côtés* A et B, d'après un *profil*
enregistré. Le sujet demande trois programmes : `new-profile` crée un profil (son nom et ses deux
côtés), `sync` synchronise les deux côtés d'un profil, `syncstat` affiche son état. La
synchronisation est *à trois voies* : pour chaque chemin, l'état du côté A, celui du côté B et le
*registre*, qui retient les dates connues lors du dernier sync, suffisent à savoir quel côté a
changé ; la table de décision du sujet dit alors quoi faire, et quand il faut demander à
l'utilisateur.

Au-delà du minimum du sujet, l'outil offre une règle de conflit choisie dans le profil ou pour un
sync (`--on-conflict`), une simulation qui n'écrit rien (`--dry-run`), une sauvegarde des versions
remplacées (`--backup`), un garde-fou contre un côté vide par erreur, un état lisible par un script
(`syncstat --format json`) et des codes retour exploitables. Le projet cible Java 25, la version
LTS courante du JDK ; il se construit avec Maven, et ses tests utilisent JUnit 6 et ArchUnit.

Le rapport présente d'abord l'architecture générale : couches, paquetages, interfaces et
déroulement d'un sync. Il détaille ensuite chaque patron employé, avec sa motivation, son
diagramme et le rôle de chaque entité, puis les patrons écartés, le format XML et sa DTD, le bilan
des principes d'architecture et les limites connues. L'annexe liste toutes les entités, paquetage
par paquetage. Les diagrammes reprennent les noms et les signatures du code ; dans les diagrammes
de classes, le rôle d'une entité dans le patron est écrit en rouge sous son nom.

# Architecture générale {#architecture}

## Une architecture hexagonale

Le code est organisé en *ports et adaptateurs* (architecture hexagonale). Le domaine contient les
règles du sujet et définit, sous forme d'interfaces appelées *ports*, ce qu'il attend du monde
extérieur : lire et écrire un côté, enregistrer un profil. Les adaptateurs implémentent ces ports
pour une technologie donnée : un dossier local, une collection WebDAV, un fichier XML, la console.
Toutes les dépendances sont orientées vers le domaine, si bien qu'on peut changer de technologie
sans toucher aux règles, et tester les règles sans disque ni réseau.

![Les quatre couches et leurs paquetages : chaque couche ne dépend que des couches situées en
dessous d'elle.](build/diag/couches.pdf){width=80%}

Le code se répartit en quatre couches, une par paquetage de premier niveau sous
`fr.univrouen.filesync` :

- **domain** : les règles du sujet. États des côtés, arborescences, détection des changements,
  table de décision, actions et plan, profil, ports. Le domaine ne dépend d'aucune autre couche et
  ne fait aucune entrée-sortie : il ne connaît ni `java.io.File`, ni `java.nio.file`, ni le client
  HTTP, ni les bibliothèques XML.
- **application** : les trois cas d'usage du sujet derrière une façade, l'exécution d'un plan, la
  résolution des conflits, les événements de progression et les enveloppes d'un côté (sauvegarde,
  journal, reprise, simulation). L'application ne dépend que du domaine et ne fait pas non plus
  d'entrée-sortie.
- **adapters** : la ligne de commande (routeur, contrôleurs, vues), la console, les deux types de
  côtés (dossier local, collection WebDAV), le stockage des profils en XML et la lecture XML
  durcie.
- **bootstrap** : la racine de composition, seul endroit qui connaît toutes les classes concrètes
  et les assemble, et les programmes `new-profile`, `sync`, `syncstat` et `filesync`, qui les
  regroupe en sous-commandes. Ils sont les seuls à toucher aux flux standard et à `System.exit`.

Ces règles ne reposent pas sur la discipline : douze règles ArchUnit les vérifient à chaque build
(voir la section *Bilan des principes d'architecture*).

## Découpage en paquetages

Le découpage suit trois principes. D'abord la couche, parce que c'est elle qui fixe le sens des
dépendances. Ensuite, dans le domaine, une notion du sujet par paquetage, pour que chaque paquetage
change pour une seule raison : la table de décision évolue dans `rule`, le format des chemins dans
`state`. Enfin, dans les adaptateurs, une technologie par paquetage, pour qu'en changer ne touche
qu'un paquetage : les deux types de côtés s'ignorent l'un l'autre, comme le stockage et la ligne de
commande. Aucun cycle n'existe entre paquetages.

| Paquetage (sous `fr.univrouen.filesync`) | Contenu | Raison d'être |
|:-----------------------------|:------------------------------------------|:------------------------------------------|
| `domain.state` | côtés, chemins relatifs, métadonnées, registre | Value Objects immuables, partagés par tout le domaine |
| `domain.tree` | arborescence d'un côté, visiteurs | structure lue d'un côté, et ses parcours |
| `domain.change` | symboles `+`, `=`, `⊥`, comparaison des dates | ce qui a changé depuis le dernier sync |
| `domain.filter` | critères sur les chemins | exclusions d'un profil, combinables |
| `domain.rule` | table de décision du sujet | une règle par ligne ; évolue avec le sujet |
| `domain.action` | actions d'un plan et leurs résultats | ce qu'on fait à un côté, séparé de la décision |
| `domain.plan` | planificateur et plan ordonné | fusion à trois voies, sans écrire |
| `domain.profile` | profil, réglages, Builder | ce que l'utilisateur crée et que le stockage garde |
| `domain.port` | `FileStore`, `ReplicaFactory`, `ProfileRepository`, et `ReplicaFactories`, qui choisit la fabrique d'après l'URI | ce que le domaine attend du monde extérieur |
| `application` | `SyncFacade` | point d'entrée unique des contrôleurs |
| `application.usecase` | créer, synchroniser, afficher l'état | un cas d'usage du sujet par classe |
| `application.execution` | exécuteur du plan | résolution des conflits puis actions, dans l'ordre |
| `application.conflict` | stratégies de conflit | une règle de conflit par classe |
| `application.event` | événements, écouteurs | progression publiée sans savoir qui écoute |
| `application.store` | sauvegarde, journal, reprise, simulation | comportements ajoutés à n'importe quel côté |
| `adapters.cli` | routeur, contrôleurs, codes retour | traduction de la ligne de commande |
| `adapters.view` | vues texte et JSON, progression | affichage, sur le flux qu'on leur donne |
| `adapters.console` | questions de conflit, mot de passe | dialogue dans le terminal |
| `adapters.replica` | rien d'autre que ses deux sous-paquetages | un sous-paquetage par type de côté |
| `adapters.replica.local` | dossier du système de fichiers | côté `file:` |
| `adapters.replica.webdav` | client et côté WebDAV | côté `http:` ou `https:` |
| `adapters.storage` | fichiers `<nom>.sync` et leur DTD | dépôt des profils, écriture atomique |
| `adapters.xml` | lecture XML durcie | partagée par le stockage et le côté WebDAV |
| `bootstrap` | racine de composition, programmes | seul endroit qui connaît tout |

: Paquetages et raison d'être de chacun.

## Conception des interfaces

Les interfaces sont courtes, définies par le code qui s'en sert, et chacune se décrit en une
phrase. Les ports du domaine sont présentés ci-dessous ; les implémentations sont indiquées en gris
avec leur paquetage.

![Les ports du domaine et leurs implémentations dans les adaptateurs.](build/diag/ports.pdf)

`FileStore`

:   Tout ce que le domaine attend d'un côté, en cinq opérations. `scan` rend l'arborescence du côté
    sans lire les chemins exclus, qu'on lui passe : un dossier exclu n'est même pas parcouru, ce qui
    compte sur un serveur distant. `write` reçoit la date à donner au fichier et rend celle que le
    côté a réellement gardée : un serveur WebDAV peut tronquer la date à la seconde ou imposer la
    sienne, et le registre doit retenir la vraie. Tous les chemins sont des `RelativePath`, qui ne
    peuvent pas sortir de la racine du côté. Un même test de contrat s'applique à chaque
    implémentation.

`FileContent`

:   Le contenu à écrire, qu'on peut rouvrir. Il n'est jamais chargé en mémoire, et une écriture
    reprise après une coupure rouvre simplement le flux.

`ReplicaFactory` et `ChangeDetector`

:   Une fabrique par type de côté : elle reconnaît les emplacements qu'elle sait ouvrir, ouvre le
    côté et fournit la façon de comparer ses dates (exacte pour un dossier local, à la seconde pour
    WebDAV). Côté et comparaison viennent toujours de la même fabrique, donc vont ensemble.

`ProfileRepository`

:   Le dépôt des profils : `exists`, `create`, qui refuse un nom déjà pris même si un autre
    processus le crée au même moment, `find` et `save`. Le domaine ignore que les profils sont des
    fichiers XML.

L'application ajoute deux interfaces d'une seule méthode : `ConflictResolutionStrategy`, qui
transforme un conflit en action (ou le laisse), et `SyncListener`, qui reçoit les événements d'un
sync. Les adaptateurs en ont quatre : `Controller` pour une sous-commande, `StatusView` et
`CreationView` pour l'affichage, `CredentialsSource` pour les identifiants d'un serveur WebDAV.

Trois choix complètent ces interfaces. Les hiérarchies fermées sont *scellées* (`sealed`) :
`FileNode`, `SyncAction`, `ActionResult`, `RegistryChange` et `SyncEvent` énumèrent leurs
variantes, si bien que le compilateur vérifie qu'un `switch` les traite toutes. Les valeurs du
domaine sont des *Value Objects* immuables, souvent des `record`, validés à la construction :
`RelativePath` refuse `..`, les chemins absolus et les caractères de contrôle, `SideLocation` les
URI qui portent des identifiants, `ProfileName` les noms qui ne feraient pas un nom de fichier
sûr. Enfin, toute dépendance arrive par le constructeur : aucune classe ne va chercher un service
dans un registre global.

## Déroulement d'un sync

Le programme `sync` se déroule en sept étapes : lire le profil, ouvrir les deux côtés, les
parcourir, planifier, résoudre les conflits avant toute écriture, exécuter le plan, puis enregistrer
le registre, une seule fois, à la fin. Les deux diagrammes de séquence suivants montrent ces étapes,
de la façade à l'exécution du plan.

![Déroulement d'un sync (1/2) : lecture du profil, ouverture et parcours des côtés,
planification.](build/diag/sequence_preparation.pdf){width=100%}

La planification n'écrit rien. Le planificateur réunit les chemins des deux côtés et ceux du
registre, donne à chacun un symbole par côté (`+` changé, `=` inchangé, `⊥` absent) et demande à la
chaîne de règles les actions à mener. Le plan obtenu est ordonné : créer les dossiers (parents
d'abord), copier, enregistrer, supprimer les fichiers, puis les dossiers vidés (enfants d'abord),
oublier les chemins disparus ; les conflits restants viennent en dernier.

![Déroulement d'un sync (2/2) : résolution des conflits, exécution du plan et enregistrement du
registre.](build/diag/sequence_execution.pdf){width=100%}

Toutes les questions de conflit sont posées avant la première écriture : un utilisateur qui
abandonne n'a rien modifié. Une action qui échoue n'arrête pas les suivantes ; elle est comptée,
et le chemin concerné garde son ancienne entrée dans le registre, si bien que le sync suivant le
reprendra. Le registre n'est enregistré qu'une fois, à la fin, et pas du tout en simulation.

## Points d'extension

L'architecture a été éprouvée par l'ajout du côté WebDAV : il n'a modifié ni le planificateur, ni
la table de décision, ni les actions. Le tableau suivant indique ce qu'il faut écrire pour les
évolutions les plus probables, et ce qui reste intact.

| Évolution | Ce qu'on ajoute | Ce qui ne change pas |
|:-------------------------|:-------------------------------------------|:------------------------------|
| Un type de côté (SFTP…) | une `ReplicaFactory` et un `FileStore` dans un paquetage `adapters.replica.<type>`, déclarés dans la racine de composition | domaine, application, autres côtés |
| Une règle de conflit | une `ConflictResolutionStrategy`, une valeur de `ConflictPolicy` et de la DTD | planificateur, exécuteur, actions |
| Un format d'affichage de l'état | une `StatusView`, proposée par `--format` | cas d'usage, autres vues |
| Une sous-commande | un `Controller` et sa `Route` | routeur, façade existante |
| Un comportement autour d'un côté (quota, chiffrement) | un `FileStoreDecorator` | côtés, actions |
| Un suivi de la progression (fichier de journal) | un `SyncListener` | exécuteur, vues existantes |

: Ce que coûtent les évolutions probables.

# Patrons de conception {#patrons}

Le tableau suivant résume les patrons employés et le problème que chacun résout. Les sections
suivantes les détaillent dans l'ordre du tableau : motivation, diagramme de la partie instanciée,
puis rôle de chaque entité.

| Patron | Où | Problème résolu |
|:--------------------------|:---------------------------------|:--------------------------------------------|
| Builder | `Profile.Builder` | construire un profil valide, avec tous les problèmes signalés d'un coup |
| Composite | `FileNode`, `RegistryChange` | traiter de la même façon un fichier et un dossier, un changement et un lot |
| Visitor | `FileNodeVisitor` | ajouter des parcours de l'arborescence sans la modifier |
| Chain of Responsibility | `SyncRule` | une règle par ligne de la table du sujet, essayées dans l'ordre |
| Command, macro-commande | `SyncAction`, `KeepBothVersions` | décider maintenant, agir plus tard, compter les échecs |
| Strategy | conflits, dates, formats | une politique interchangeable par conflit, par côté, par format |
| Observer, Null Object | `SyncListener` | afficher et compter la progression sans que l'exécuteur le sache |
| Decorator, Proxy | `FileStoreDecorator` | sauvegarde, journal, reprise et simulation sur n'importe quel côté |
| Abstract Factory | `ReplicaFactory` | un côté et sa comparaison des dates, toujours de la même famille |
| Facade | `SyncFacade` | un seul point d'entrée pour les contrôleurs |
| Template Method, Repository | `AbstractFileRepository` | écriture atomique commune, format propre au dépôt |
| Adapter | `LocalFileStore`, `WebDavFileStore` | brancher `java.nio.file` et HTTP sur le port `FileStore` |
| MVC-R, Factory Method | `CliRouter`, `Route` | séparer la ligne de commande, l'affichage et le métier |
| Singleton (énumération) | sept stratégies sans état | une instance partagée sans état global modifiable |
| Specification | `PathSpecification` | combiner les critères d'exclusion |

: Patrons employés.

## Builder

**Motivation.** Un profil réunit un nom, deux côtés, des exclusions, une règle de conflit et un
registre. Certains éléments sont facultatifs, et certaines règles portent sur plusieurs éléments à
la fois : A et B ne doivent être ni le même dossier ni imbriqués l'un dans l'autre. Un constructeur
à six paramètres serait illisible et ne signalerait qu'un problème à la fois. `Profile.Builder`
reçoit les éléments un à un, sous leur forme brute (texte, URI), et `build()` vérifie tout :
l'exception `InvalidProfileException` liste alors *tous* les problèmes, que la ligne de commande
affiche d'un coup. Le profil obtenu est immuable ; `toBuilder()` repart d'un profil existant pour
en produire une variante, par exemple avec un nouveau registre.

![Builder : construction validée d'un profil.](build/diag/builder.pdf)

| Rôle | Entité |
|:-----------------------|:----------------------------------------------------------|
| Builder (et ConcreteBuilder) | `Profile.Builder`, seul constructeur, d'où une seule classe |
| Product | `Profile` (immuable) |
| Director | aucun : `CreateProfile` et `ProfileXmlMapper` enchaînent eux-mêmes les appels |
| Refus | `InvalidProfileException`, avec la liste des problèmes |

Le patron se passe ici de Director : les deux clients construisent un profil de façons différentes
(depuis la ligne de commande, depuis le fichier), et aucun préréglage partagé n'existe.

## Composite

**Motivation.** Un côté est une arborescence : un dossier contient des fichiers et des dossiers.
Le parcours d'un côté, le planificateur et l'affichage doivent traiter un élément sans se demander
s'il est un fichier ou un dossier. `FileNode` est l'élément commun ; `FileEntry` est la feuille,
avec ses métadonnées ; `DirectoryEntry` est le composite, avec ses enfants. `FileStore.scan` rend
la racine de cet arbre. Le même patron structure les changements à appliquer au registre : une
action rend un `RegistryChange`, qui est un ajout (`Put`), un retrait (`Remove`) ou un lot
(`Batch`) ; la macro-commande `KeepBothVersions` rend ainsi un lot, que le registre applique comme
un changement simple.

![Composite : l'arborescence d'un côté (en haut) et les changements du registre (en
bas).](build/diag/composite.pdf)

| Rôle | Arborescence d'un côté | Changements du registre |
|:-----------------|:-------------------------------------|:------------------------------------|
| Component | `FileNode` | `RegistryChange` |
| Leaf | `FileEntry` | `RegistryChange.Put`, `RegistryChange.Remove` |
| Composite | `DirectoryEntry` | `RegistryChange.Batch` |
| Client | `FileStore.scan` (construit), les visiteurs | `Registry.apply` |

Les deux hiérarchies sont scellées : leurs variantes sont connues du compilateur, ce qui prépare
le patron suivant.

## Visitor

**Motivation.** L'arborescence d'un côté sert à plusieurs traitements : un instantané qui associe
chaque chemin à son élément, pour que le planificateur retrouve un chemin sans reparcourir
l'arbre, et des statistiques (fichiers, dossiers, octets), affichées au début d'un sync détaillé.
D'autres pourraient s'ajouter, comme un calcul de taille par dossier. Le Visitor ajoute un traitement sans
modifier les classes de l'arbre. Il convient d'autant mieux que la hiérarchie est fermée :
`FileNode` n'admet que deux variantes, donc l'interface `FileNodeVisitor<R>` n'a que deux méthodes,
et le paramètre `R` évite tout transtypage.

![Visitor : instantané et statistiques d'une arborescence.](build/diag/visitor.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Visitor | `FileNodeVisitor<R>` |
| ConcreteVisitor | `SnapshotVisitor` (instantané), `StatisticsVisitor` (statistiques) |
| Element | `FileNode`, par sa méthode `accept` |
| ConcreteElement | `FileEntry`, `DirectoryEntry` |
| ObjectStructure | l'arbre rendu par `FileStore.scan` |
| Client | `Snapshot.of`, `Synchronize` |

## Chain of Responsibility

**Motivation.** Le cœur du sujet est une table de décision : selon l'état d'un chemin sur A et sur
B par rapport au registre, copier dans un sens, supprimer, ne rien faire ou signaler un conflit.
Coder cette table en une cascade de `if` la rendrait difficile à relire contre le sujet et
fragile à faire évoluer. Chaque ligne de la table devient une règle, qui décide si elle s'applique
et rend alors une `Decision`. La chaîne essaie les règles dans l'ordre et s'arrête à la première
qui répond. `TypeMismatchRule` vient en tête : elle traite le cas, absent de la table, d'un
fichier face à un dossier du même nom.

![Chain of Responsibility : une règle par ligne de la table du
sujet.](build/diag/chaine.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Handler | `SyncRule` |
| ConcreteHandler | `TypeMismatchRule` ; chaque constante de `DecisionTable`, de `NEW_IN_A` (ligne 1) à `GONE_FROM_BOTH_SIDES` (ligne 9) |
| Chaîne | `SyncRuleChain`, qui est elle-même une `SyncRule` |
| Client | `SyncPlanner` |
| Requête et réponse | `Situation` (un symbole par côté) et `Decision` (les actions) |

Chaque constante de `DecisionTable` porte le numéro de sa ligne dans le sujet et les deux symboles
qu'elle traite, ce qui rend la table vérifiable d'un coup d'œil ; un test la parcourt ligne par
ligne.

## Command et macro-commande

**Motivation.** Le planificateur décide de tout avant que rien ne soit écrit. Ses décisions doivent
donc devenir des objets, qu'on peut afficher (simulation), réordonner (dossiers avant fichiers),
remplacer (un conflit résolu devient une copie) puis exécuter un à un, en comptant les échecs sans
s'arrêter. Chaque action est une commande qui agit sur les deux côtés et rend un résultat : réussite
avec le changement à apporter au registre, échec avec sa cause, ou action laissée de côté.
`KeepBothVersions` est une macro-commande : elle copie la version écartée des deux côtés sous un
autre nom, puis remplace l'autre version sous le nom d'origine ; ses étapes s'arrêtent à la
première erreur, si bien qu'aucune version n'est écrasée avant d'avoir été mise à l'abri.

![Command : les actions d'un plan, exécutées par `PlanExecutor` sur les deux
côtés.](build/diag/commande.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Command | `SyncAction` (interface scellée) |
| ConcreteCommand | `CopyFile`, `DeleteFile`, `CreateDirectory`, `DeleteDirectory`, `RecordEntry`, `ForgetEntry`, `Conflict` |
| MacroCommand | `KeepBothVersions` |
| Invoker | `PlanExecutor` |
| Receiver | `Replicas`, c'est-à-dire les deux `FileStore` |
| Client | `SyncPlanner`, qui crée les commandes ; les stratégies de conflit, qui remplacent un `Conflict` |
| Résultat | `ActionResult` : `Success`, `Failure`, `Skipped` |

`RecordEntry` et `ForgetEntry` ne touchent à aucun côté : ils ne modifient que le registre, quand un
chemin est déjà identique des deux côtés ou a disparu des deux.

## Strategy

Le patron sert trois fois, pour trois variations indépendantes.

**Règles de conflit.** Quand un fichier a changé des deux côtés, le sujet demande de poser la
question à l'utilisateur. Un script ne peut pas répondre : le profil, ou l'option `--on-conflict`
pour un sync, choisit donc une règle. Chaque règle est une stratégie ; `ConflictStrategies` choisit
la bonne d'après la politique, et l'exécuteur les applique toutes avant la première écriture. La
stratégie qui pose la question vit dans les adaptateurs, car elle dialogue avec la console :
l'application n'en connaît que l'interface.

![Strategy : les règles de conflit.](build/diag/strategie_conflits.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Strategy | `ConflictResolutionStrategy` |
| ConcreteStrategy | `InteractiveConflictStrategy` (`ask`), `NewestWins` (`newest`), `KeepBoth` (`keep-both`), `PreferSide` (`prefer-a`, `prefer-b`), `SkipConflicts` (`skip`) |
| Context | `PlanExecutor` |
| Choix de la stratégie | `ConflictStrategies.forPolicy`, appelé par `Synchronize` |

**Comparaison des dates.** Un dossier local garde les dates à la précision de son système de
fichiers, souvent bien plus fine que la seconde ; un serveur WebDAV ne les rend qu'à la seconde, au
format des dates HTTP. Comparer exactement une date locale à
une date WebDAV verrait des changements partout. Chaque côté compare donc ses dates à sa propre
précision, avec la stratégie que fournit sa fabrique.

![Strategy : la comparaison des dates, choisie par côté.](build/diag/strategie_dates.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Strategy | `ChangeDetector` |
| ConcreteStrategy | `ExactDateDetector` (côté local), `SecondPrecisionDateDetector` (côté WebDAV) |
| Context | `StatusClassifier`, avec un détecteur par côté |
| Fournisseur | `ReplicaFactory.changeDetector()` |

**Formats d'affichage.** `syncstat --format text|json` choisit une `StatusView` : `TextStatusView`
ou `JsonStatusView`. Ce troisième emploi est décrit avec le patron MVC-R.

## Observer et Null Object

**Motivation.** Pendant un sync, plusieurs parties veulent suivre la progression : la console
affiche chaque opération en mode détaillé, le bilan compte les réussites, les échecs et les
conflits, et un mode silencieux ne veut rien. L'exécuteur ne doit connaître aucune d'elles. Il
publie des événements à des écouteurs qu'on lui donne à la construction. Le journal des côtés
publie aussi chaque accès par le même canal. Le mode `--quiet` branche un écouteur qui ne fait
rien (Null Object) : aucun test `if (quiet)` n'apparaît dans le code.

![Observer : l'exécuteur publie, les écouteurs affichent ou
comptent.](build/diag/observateur.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Subject | `PlanExecutor`, par `publish` |
| Observer | `SyncListener` |
| ConcreteObserver | `ConsoleProgressView` (affichage), `SyncReport` (bilan) |
| Null Object | `SilentListener` (`--quiet`) |
| Événement | `SyncEvent` : `Started`, `StoreAccess`, `Retrying`, `DateNotKept`, `PlanReady`, `ActionDone`, `Finished` |
| Autres émetteurs | `LoggingFileStore` (par `PlanExecutor.publish`), `RetryingFileStore` (directement à l'écouteur) |

Le Null Object sert ailleurs pour la même raison : `Registry.empty()` est le registre d'un profil
jamais synchronisé, `StatusView.SILENT` et `CreationView.SILENT` sont les vues du mode silencieux.

## Decorator et Proxy

**Motivation.** Quatre comportements peuvent s'ajouter à un côté, quel qu'il soit : garder une
copie de chaque version remplacée ou supprimée (`--backup`), publier chaque opération (journal),
reprendre une opération qui échoue pour une raison passagère (coupure réseau, serveur surchargé),
et ne rien écrire du tout (`--dry-run`). Les coder dans chaque type de côté les dupliquerait ; les
coder dans les actions mêlerait des préoccupations sans rapport. Chacun est donc une enveloppe qui
implémente `FileStore` en déléguant au côté enveloppé. Les enveloppes s'empilent : `Synchronize`
place la reprise au plus près du côté réel, puis la sauvegarde ou la simulation, puis le journal à
l'extérieur. La simulation est un Proxy plutôt qu'un Decorator : elle contrôle l'accès au côté
réel, en laissant passer les lectures et en arrêtant les écritures. Le plan suit ainsi exactement le
chemin d'un vrai sync.

![Decorator et Proxy : enveloppes d'un côté.](build/diag/decorateur.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Component (et Subject du Proxy) | `FileStore` |
| ConcreteComponent (et RealSubject) | `LocalFileStore`, `WebDavFileStore` |
| Decorator | `FileStoreDecorator`, classe abstraite qui délègue tout |
| ConcreteDecorator | `BackupFileStore`, `LoggingFileStore`, `RetryingFileStore` |
| Proxy | `DryRunFileStore` |
| Client | `Synchronize`, qui empile les enveloppes ; les actions, qui s'en servent sans le savoir |

La reprise suit une `RetryPolicy` : trois tentatives au plus, avec une pause qui double, et
seulement pour une `TransientStoreException`. Chaque côté rend ses opérations sûres à recommencer :
le côté WebDAV, par exemple, reconnaît à sa taille et à sa date une écriture dont la réponse s'est
perdue.

## Abstract Factory

**Motivation.** Un type de côté forme une famille : le côté lui-même et la façon de comparer ses
dates. Mélanger les familles, par exemple comparer à la milliseconde les dates d'un serveur WebDAV,
produirait de faux changements à chaque sync. Une fabrique par type de côté garantit la cohérence
de la famille. `ReplicaFactories` choisit la fabrique d'après le schéma de l'URI du côté (`file:`,
`http:`, `https:`) ; ajouter un type de côté revient à ajouter une fabrique, sans modifier ses
clients. La fabrique WebDAV partage aussi entre les deux côtés d'un sync un client HTTP, ses
connexions et les identifiants obtenus.

![Abstract Factory : une famille de produits par type de côté.](build/diag/fabrique.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| AbstractFactory | `ReplicaFactory` |
| ConcreteFactory | `LocalReplicaFactory` (`file:`), `WebDavReplicaFactory` (`http:`, `https:`) |
| AbstractProduct | `FileStore`, `ChangeDetector` |
| ConcreteProduct | `LocalFileStore` et `ExactDateDetector` ; `WebDavFileStore` et `SecondPrecisionDateDetector` |
| Client | `Synchronize` ; `CreateProfile`, qui vérifie qu'un côté s'ouvre |
| Choix de la fabrique | `ReplicaFactories.factoryFor` |

## Facade

**Motivation.** Les trois contrôleurs de la ligne de commande n'ont pas à connaître l'organisation
interne de l'application : ses cas d'usage, leurs dépendances, l'ordre des appels. `SyncFacade`
offre une méthode par programme du sujet et délègue au cas d'usage correspondant. Une règle
ArchUnit vérifie que les contrôleurs ne passent que par elle ; on peut ainsi réorganiser
l'application sans toucher à la ligne de commande.

![Facade : un point d'entrée unique pour les contrôleurs.](build/diag/facade.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Facade | `SyncFacade` |
| Sous-système | `CreateProfile`, `Synchronize`, `ShowStatus`, et le domaine derrière eux |
| Clients | `NewProfileController`, `SyncController`, `StatusController` |

## Template Method et Repository

**Motivation.** Enregistrer un profil ne doit jamais laisser un fichier à moitié écrit : une
coupure pendant l'écriture doit laisser l'ancien fichier ou le nouveau. L'algorithme est toujours
le même : écrire dans un fichier temporaire du même dossier, le forcer sur le disque, puis le mettre
en place d'un seul geste ; créer sans écraser un fichier existant, même si un autre processus le
crée au même moment. Seuls changent le nom du fichier et son format. `AbstractFileRepository` fixe
l'algorithme (`store`, `storeNew`, `load`) et laisse trois opérations aux sous-classes :
`fileName`, `write` et `read`. Le patron Repository donne au domaine une collection de profils
(`ProfileRepository`) sans qu'il sache qu'ils sont des fichiers XML.

![Template Method et Repository : stockage des
profils.](build/diag/patron_methode.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| AbstractClass | `AbstractFileRepository<K, V>`, avec les méthodes patrons `store`, `storeNew` et `load` |
| ConcreteClass | `SyncFileRepository`, qui fournit `fileName`, `write` et `read` |
| Repository | `ProfileRepository`, port du domaine implémenté par `SyncFileRepository` |
| Format | `ProfileXmlMapper`, qui traduit un profil en XML et inversement |

## Adapter

**Motivation.** Le port `FileStore` exprime ce dont le domaine a besoin, dans ses propres termes :
chemins relatifs, arborescence, dates. Les bibliothèques du JDK parlent une autre langue :
`java.nio.file.Files` manipule des `Path` absolus et des attributs, `java.net.http.HttpClient`
envoie des requêtes. Deux adaptateurs traduisent l'une vers l'autre. `LocalFileStore` refuse de
suivre un lien symbolique et ne sort jamais de la racine du côté. `WebDavFileStore` traduit chaque
opération en requêtes WebDAV : `PROPFIND` pour parcourir, `GET` pour lire, `PUT` et `DELETE`
conditionnels pour ne jamais écraser un fichier changé sur le serveur depuis le parcours, `MKCOL`
pour créer un dossier. Il s'appuie sur `WebDavClient`, qui gère les identifiants, les délais et les
erreurs passagères.

![Adapter : les deux côtés traduisent le port vers le
JDK.](build/diag/adaptateur.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Target | `FileStore` |
| Adapter | `LocalFileStore`, `WebDavFileStore` |
| Adaptee | `java.nio.file.Files` ; `java.net.http.HttpClient`, par `WebDavClient` |
| Client | les actions du plan et `Synchronize` |

## MVC-R et Factory Method

**Motivation.** La ligne de commande mêle trois préoccupations qui changent pour des raisons
différentes : lire les arguments, appeler le métier, afficher le résultat. MVC-R les sépare et
ajoute un routeur. `CliRouter` lit les options communes (`--help`, `--quiet`, `--verbose`, `--`),
choisit la sous-commande et traite ce qu'aucun contrôleur ne traite : l'aide et les erreurs
imprévues. Chaque contrôleur lit ses propres arguments, appelle la façade (le modèle), confie
l'affichage à ses vues et rend un code retour. Les vues écrivent sur le flux qu'on leur donne, ce
qui les rend testables. Chaque `Route` porte la fabrique de son contrôleur (Factory Method) : le
routeur crée le contrôleur seulement quand la sous-commande est choisie, avec les options communes
lues. La vue de l'état est une Strategy choisie par `--format` ; en mode `--quiet`, des Null
Objects remplacent les vues.

![MVC-R : routeur, contrôleurs, modèle et vues de la ligne de
commande.](build/diag/mvcr.pdf){width=82%}

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Router | `CliRouter` |
| Controller | `Controller` ; `NewProfileController`, `SyncController`, `StatusController` |
| Model | `SyncFacade`, et le domaine derrière elle |
| View | `TextCreationView`, `TextStatusView`, `JsonStatusView`, `ConsoleProgressView` |
| Factory Method | `Route.controller()`, une `Function<GlobalOptions, Controller>` |
| Strategy et Null Object des vues | `StatusView` choisie par `--format` ; `StatusView.SILENT`, `CreationView.SILENT` |

Le même routeur sert les quatre programmes : `filesync` propose les trois sous-commandes, tandis que
`new-profile`, `sync` et `syncstat` sont chacun limités à la sienne.

## Singleton, par énumération

**Motivation.** Plusieurs stratégies n'ont aucun état : comparer deux dates, ignorer un conflit,
choisir la version la plus récente, ne rien écouter. En créer une instance à chaque usage serait
inutile, et une seule instance partagée ne pose aucun problème puisqu'elle ne change jamais. Chacune
est une énumération à une constante, `INSTANCE` : la JVM garantit l'unicité, y compris en cas de
sérialisation, sans code de synchronisation. Ces singletons ne servent jamais à atteindre un
service : ils sont passés en paramètre comme n'importe quelle stratégie, et une règle ArchUnit
interdit tout état global modifiable.

![Singletons : sept stratégies sans état, chacune une énumération à une
constante.](build/diag/singletons.pdf)

| Singleton | Interface | Rôle |
|:------------------------------------|:------------------------------------|:----------------------------|
| `NewestWins` | `ConflictResolutionStrategy` | garde la version la plus récente |
| `SkipConflicts` | `ConflictResolutionStrategy` | laisse les conflits en place |
| `ExactDateDetector` | `ChangeDetector` | compare les dates d'un dossier local |
| `SecondPrecisionDateDetector` | `ChangeDetector` | compare les dates à la seconde (WebDAV) |
| `SilentListener` | `SyncListener` | n'écoute rien (`--quiet`) |
| `StatisticsVisitor` | `FileNodeVisitor<Statistics>` | compte fichiers, dossiers et octets |
| `TypeMismatchRule` | `SyncRule` | traite un fichier face à un dossier |

## Specification

**Motivation.** Un profil exclut des chemins par des motifs glob (`*.tmp`, `build/**`), et la
synchronisation ajoute ses propres exclusions, comme le dossier des sauvegardes. Ces critères
doivent se combiner sans que le parcours d'un côté sache d'où ils viennent. `PathSpecification`
représente un critère sur un chemin et se combine par `and`, `or` et `not`. `GlobSpecification`
traduit chaque motif du profil en expression régulière : un motif sans `/` porte sur le nom, à toute
profondeur, un motif avec `/` sur le chemin depuis la racine, et un dossier exclu l'est avec tout
son contenu. Le parcours d'un côté reçoit le critère combiné et ignore les chemins qui le
satisfont.

![Specification : les exclusions, combinables.](build/diag/specification.pdf)

| Rôle | Entité |
|:-------------------|:-------------------------------------------------------|
| Specification | `PathSpecification`, avec `and`, `or`, `not` et `none()` |
| ConcreteSpecification | `GlobSpecification` |
| Clients | `SyncSettings.excluded()`, qui la fournit ; `FileStore.scan` et `SyncPlanner`, qui l'appliquent |

## Autres principes de conception

Deux principes complètent ces patrons sans être des patrons du catalogue.

- **Value Object.** `RelativePath`, `FileMetadata`, `RegistryEntry`, `SideLocation` et
  `ProfileName` sont immuables, comparés par valeur et validés à la construction : un objet
  invalide ne peut pas exister, donc aucune méthode n'a à le vérifier.
- **Racine de composition.** `CompositionRoot` crée chaque service une fois et l'injecte par
  constructeur. C'est le seul endroit qui assemble les classes concrètes ; il remplace le
  « Singleton initialisable » de la première version, qui faisait de chaque service un état global.

# Patrons écartés {#ecartes}

Certains patrons ont été envisagés puis écartés, faute de problème réel à résoudre. Les ajouter
aurait compliqué le code sans rien apporter.

| Patron | Raison |
|:---------------------------|:----------------------------------------------------------|
| Singleton initialisable | utilisé dans la version d'avril 2025 : un état global, initialisé dans un ordre précis et partagé d'un test à l'autre ; remplacé par la racine de composition et l'injection par constructeur |
| Service Locator | anti-patron : les dépendances deviennent invisibles ; l'injection explicite le remplace |
| Director du Builder | utile seulement si des préréglages de profils apparaissent |
| Prototype | aucun objet coûteux à créer qu'il faudrait cloner |
| Flyweight | aucun grand nombre d'objets identiques à partager |
| Bridge | une seule dimension de variation par abstraction ; Strategy et Abstract Factory suffisent |
| Mediator | la façade et la racine de composition suffisent ; aucun groupe d'objets ne dialogue en tous sens |
| Memento | le registre est remplacé d'un bloc en fin de sync, et les sauvegardes couvrent le contenu des fichiers |
| State | aucun objet dont le comportement change selon son état ; à revoir pour un sync qu'on pourrait reprendre après une interruption |
| Interpreter | la grammaire des motifs glob ne justifie pas un arbre syntaxique : chaque motif est traduit en expression régulière, que `java.util.regex` interprète |
| Iterator | le Visitor et `Iterable` du JDK couvrent les parcours |
| Proxy de confinement | un `FileStore` qui vérifierait que chaque chemin reste dans la racine n'attraperait rien : `RelativePath` refuse déjà `..`, les chemins absolus et les caractères de contrôle, et `LocalFileStore` ne suit aucun lien symbolique |

: Patrons envisagés puis écartés.

# Format XML et DTD {#dtd}

Chaque profil est enregistré dans un seul fichier, `<nom>.sync`, qui contient aussi son registre.
Le fichier est rangé dans le dossier désigné par la variable d'environnement `FILESYNC_HOME`, ou à
défaut dans le dossier courant. Recréer un profil repart ainsi d'un registre vide. La DTD suivante
décrit ce format ; elle est livrée avec le programme, dans
`src/main/resources/fr/univrouen/filesync/adapters/storage/`.

```{.xml include="../projet/src/main/resources/fr/univrouen/filesync/adapters/storage/sync.dtd"}
```

Exemple de fichier, après un premier sync :

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE sync SYSTEM "sync.dtd">
<sync version="2">
  <profile on-conflict="ask">
    <name>monProfil</name>
    <side id="A">file:///home/alice/A/</side>
    <side id="B">https://cloud.exemple.fr/remote.php/dav/files/alice/B/</side>
    <exclude>*.tmp</exclude>
  </profile>
  <registry last-sync="2026-12-09T18:59:47Z">
    <entry type="directory">docs</entry>
    <entry date-a="2026-12-01T10:00:00.123Z" date-b="2026-12-01T10:00:00Z">docs/notes.txt</entry>
  </registry>
</sync>
```

Les choix du format sont les suivants.

- **Un fichier par profil.** Profil et registre changent ensemble, à la fin de chaque sync : les
  réunir permet de les écrire d'un seul geste atomique.
- **Une date par côté.** Le registre retient la date du fichier sur chaque côté, car un côté peut ne
  pas garder la date exacte : un serveur WebDAV la tronque à la seconde, ou impose la sienne. Dans
  l'exemple, `date-b` est la date de la copie sur le serveur. Les dates sont en ISO 8601 et en UTC.
- **Les côtés sont des URI**, sans identifiants : le mot de passe d'un serveur WebDAV n'est jamais
  écrit dans le fichier, ni passé sur la ligne de commande. Il vient de l'environnement
  (`FILESYNC_WEBDAV_USER`, `FILESYNC_WEBDAV_PASSWORD`) ou d'une invite masquée.
- **Une version figée** (`version="2"`) : un fichier d'un autre format est refusé clairement plutôt
  que mal lu.
- **Une règle de conflit par défaut** (`on-conflict`) : `ask`, comme le demande le sujet, sauf choix
  contraire au moment de la création du profil.

La lecture est durcie. Un fichier sans ce `DOCTYPE`, avec un autre, ou qui déclare quoi que ce soit
dans son `DOCTYPE` (entités comprises) est refusé avant toute lecture ; aucune entité externe n'est
résolue, ce qui écarte les attaques XXE. La DTD est servie depuis le programme lui-même et le
document est validé strictement : un fichier invalide est refusé avec sa ligne et la cause.

# Bilan des principes d'architecture {#bilan}

## Principes SOLID

| Principe | Application |
|:-------------------------|:----------------------------------------------------------------|
| Responsabilité unique (SRP) | le planificateur décide, les actions agissent, l'exécuteur enchaîne, les vues affichent, les contrôleurs traduisent la ligne de commande ; chaque paquetage du domaine porte une notion du sujet |
| Ouvert/fermé (OCP) | un type de côté s'ajoute par une fabrique (le côté WebDAV n'a modifié ni le planificateur ni la table), une règle de conflit par une stratégie, un format d'affichage par une vue, une sous-commande par une route |
| Substitution de Liskov (LSP) | le même test de contrat passe sur chaque `FileStore` (en mémoire, dossier local, collection WebDAV, côté enveloppé par le journal, la sauvegarde ou la reprise) et sur chaque `ProfileRepository` ; seule la simulation s'en écarte, par définition, puisqu'elle n'écrit rien |
| Séparation des interfaces (ISP) | des interfaces courtes : `FileStore` a cinq opérations, `SyncListener`, `ConflictResolutionStrategy`, `ChangeDetector` et `Controller` une seule |
| Inversion des dépendances (DIP) | le domaine définit ses ports, les adaptateurs les implémentent ; tout est injecté par constructeur depuis la racine de composition |

: Application des principes SOLID.

## Couplage et cohésion vérifiés

Les règles d'architecture sont des tests ArchUnit, exécutés à chaque build. Une dépendance interdite
fait échouer le build, ce qui empêche l'architecture de se dégrader au fil des modifications.

1. Le domaine ne dépend d'aucune autre couche.
2. L'application ne dépend que du domaine.
3. Ni le domaine ni l'application ne font d'entrée-sortie.
4. Aucun cycle n'existe entre paquetages.
5. Les adaptateurs ignorent la racine de composition.
6. Les adaptateurs de côtés et celui du stockage s'ignorent l'un l'autre.
7. Les types de côtés s'ignorent : dossier local et collection WebDAV.
8. Les contrôleurs passent par la façade et confient l'affichage aux vues.
9. Les vues et les questions ignorent les contrôleurs et les adaptateurs de sortie.
10. Seule la racine de composition touche aux flux standard.
11. Seuls les points d'entrée appellent `System.exit`.
12. Aucun état global modifiable n'existe.

## Qualité vérifiée par le build

- **Tests.** Le build exécute 550 cas de test, dont les scénarios d'acceptation et les règles
  d'architecture. Ils couvrent le domaine (les neuf lignes de la table du sujet une par une,
  le plan complet sur deux côtés en mémoire), l'application (chaque règle de conflit, la reprise,
  la simulation, la sauvegarde, le garde-fou), la ligne de commande (messages, codes retour, vues
  texte et JSON), le côté WebDAV (requêtes conditionnelles, pannes simulées, identifiants, réponses
  hostiles) et les vrais dossiers (liens symboliques, écriture atomique, fichiers hostiles). Ils
  n'utilisent aucune bibliothèque de simulacres : les ports sont remplacés par des doubles en
  mémoire.
- **Tests de contrat.** Un même jeu de tests s'applique à chaque implémentation d'un port ; c'est
  la vérification concrète du principe de Liskov.
- **Scénarios d'acceptation.** Vingt scénarios, S1 à S13, lancent chaque programme dans sa propre
  JVM, sur des dossiers temporaires et sur un serveur WebDAV de test. Un script shell les rejoue
  sans Maven, contre un vrai serveur si on lui en donne un.
- **Couverture.** Les tests exécutent environ 92 % des lignes du code (mesure du 11 décembre 2026) ;
  le build échoue en dessous de 80 % (règle JaCoCo).
- **Documentation.** La Javadoc de toutes les classes se génère sans aucun avertissement de
  `doclint` ; le build échoue au premier avertissement.
- **Compilation** sans aucun avertissement (`-Xlint:all`).

## Sécurité

Les choix de sécurité suivent la même logique de défense par construction : un chemin relatif ne
peut pas sortir de sa racine, un lien symbolique n'est jamais suivi, un fichier XML ne peut pas
déclarer d'entité, un mot de passe n'apparaît ni dans un fichier ni sur la ligne de commande et
n'est jamais envoyé en clair à une autre machine que la machine locale, et une écriture WebDAV ne
peut pas écraser un fichier modifié sur le serveur depuis le parcours.

# Limites connues {#limites}

Aucune fonctionnalité n'est un bouchon : les trois programmes du sujet, les options décrites et le
côté WebDAV sont complets et testés. Les limites suivantes tiennent au protocole WebDAV, aux
systèmes de fichiers ou à des choix assumés.

- **Dates WebDAV à la seconde.** Un serveur WebDAV rend la date d'un fichier au format des dates
  HTTP, donc à la seconde. Si un fichier est modifié sur le serveur dans la seconde même où le
  registre a retenu sa date, la modification passe inaperçue : la comparaison ne repose que sur les
  dates. Elle n'est vue qu'au sync suivant, si la date a changé d'ici là.
- **Dates imposées par le serveur.** FileSync envoie la date d'origine dans l'en-tête `X-OC-MTime`,
  que Nextcloud et ownCloud respectent. Un serveur qui l'ignore, comme Apache avec `mod_dav`, date
  le fichier du moment de l'écriture. Le registre retient alors la date obtenue, si bien qu'aucun
  faux changement n'apparaît au sync suivant, mais la date d'origine est perdue de ce côté ; le
  bilan compte ces fichiers.
- **Suppression d'un dossier sans ETag.** Avant de supprimer un dossier WebDAV, FileSync vérifie
  qu'il est vide, puis envoie `DELETE` sous condition de son ETag. Si le serveur ne donne pas d'ETag
  fort pour les dossiers, la suppression n'est pas conditionnelle : un fichier déposé sur le serveur
  entre la vérification et la suppression serait supprimé avec le dossier.
- **Fichier modifié pendant le sync.** Un fichier modifié sur le serveur entre le parcours et
  l'écriture n'est jamais écrasé : l'action échoue (réponse 412) au lieu d'ouvrir un conflit. Le
  sync suivant voit le changement et applique la table.
- **Deux sync simultanés.** Aucun verrou n'empêche de lancer deux fois en même temps le sync d'un
  même profil ; le registre enregistré en dernier l'emporte. Le fichier du profil reste toutefois
  intact, grâce à l'écriture atomique.
- **Serveurs réels.** Le côté WebDAV a été testé contre un serveur de test qui reproduit les deux
  comportements connus (dates gardées comme Nextcloud, dates imposées et redirections comme
  Apache), pas contre une installation réelle. La recette shell permet de le faire.
- **Liens symboliques.** Un lien symbolique n'est jamais suivi ni synchronisé : c'est un choix de
  sécurité, pas un oubli.
- **Noms interdits par Windows.** Un fichier dont le nom contient un caractère que Windows
  interdit (`< > : " | ? *`), venu d'un serveur WebDAV ou d'un dossier Linux, ne peut pas être
  copié dans un dossier local sous Windows. L'action échoue proprement et compte dans le bilan ;
  le fichier reste intact de l'autre côté, et le sync suivant réessaie.

# Conclusion {#conclusion}

Cette version de FileSync répond au sujet avec une architecture hexagonale dont chaque règle est
vérifiée à chaque build. Les patrons employés ont chacun une raison d'être dans le sujet : la table
de décision devient une chaîne de règles, les décisions deviennent des commandes exécutées après
coup, les variations (règle de conflit, précision des dates, format d'affichage) deviennent des
stratégies, et les comportements ajoutés à un côté deviennent des enveloppes. Les patrons écartés
le sont faute de problème à résoudre.

L'ajout du côté WebDAV a servi d'épreuve : il n'a modifié ni le domaine ni les cas d'usage,
seulement ajouté une fabrique, un côté et son client. Les évolutions les plus probables, un autre
type de côté, une autre règle de conflit, un autre format de sortie, suivraient le même chemin.

# Annexe A : entités par paquetage {#annexe .unnumbered}

```{=latex}
\markboth{Annexe A : entités par paquetage}{}
```

Le tableau de chaque paquetage liste ses classes, interfaces, records et énumérations, types
imbriqués compris, avec leur responsabilité en une phrase. Il est produit à partir de la Javadoc
du code, ce qui garantit qu'il reste à jour. Les noms de paquetages commencent par
`fr.univrouen.filesync`, abrégé en « … ». La Javadoc complète se trouve dans le dossier `javadoc`
de l'archive.
