"""Diagrammes UML du rapport.

Chaque diagramme reprend les noms et les signatures du code.
Le rôle d'une entité dans le patron figure en rouge sous son nom.
Usage : python3 -I diagrammes.py <dossier de sortie>   (produit <nom>.dot et <nom>.pdf)
"""
import html
import subprocess
import sys
from pathlib import Path

FONT = "DejaVu Sans Condensed"
FILL = {"interface": "#E8F0FB", "abstract": "#F0F0F0", "class": "#FFFFFF", "record": "#EDF6EC",
        "enum": "#FDF5E2", "jdk": "#F6F6F6", "package": "#F7F3EA"}
STEREOTYPE = {"interface": "«interface»", "abstract": "«abstract»", "record": "«record»", "enum": "«enum»",
              "jdk": "«JDK»"}
ROLE = "#A0290F"


def esc(text):
    return html.escape(text, quote=False)


class Diagram:
    def __init__(self, rankdir="BT", nodesep=0.35, ranksep=0.5):
        self.rankdir = rankdir
        self.nodesep = nodesep
        self.ranksep = ranksep
        self.lines = []

    def cls(self, node, name, kind="class", role=None, ops=(), width=None, tag=None):
        header = []
        if kind in STEREOTYPE:
            header.append('<FONT POINT-SIZE="8.5">' + esc(STEREOTYPE[kind]) + "</FONT>")
        title = "<B>" + esc(name) + "</B>"
        if kind == "abstract":
            title = "<I>" + title + "</I>"
        header.append(title)
        if role:
            header.append('<FONT POINT-SIZE="8.5" COLOR="' + ROLE + '"><I>' + esc(role) + "</I></FONT>")
        if tag:
            header.append('<FONT POINT-SIZE="8" COLOR="#6A6A6A">' + esc(tag) + "</FONT>")
        rows = ['<TR><TD BGCOLOR="' + FILL[kind] + '">' + "<BR/>".join(header) + "</TD></TR>"]
        if ops:
            body = "<BR ALIGN=\"LEFT\"/>".join(esc(op) for op in ops) + '<BR ALIGN="LEFT"/>'
            rows.append('<TR><TD ALIGN="LEFT" BALIGN="LEFT"><FONT POINT-SIZE="8.5">' + body + "</FONT></TD></TR>")
        color = "#9A9A9A" if kind == "jdk" else "#4A4A4A"
        label = ('<<TABLE BORDER="1" CELLBORDER="0" CELLSPACING="0" CELLPADDING="3" COLOR="' + color
                 + '" BGCOLOR="#FFFFFF"' + (' WIDTH="' + str(width) + '"' if width else "") + ">"
                 + "".join(rows) + "</TABLE>>")
        self.lines.append('  {} [label={}];'.format(node, label))
        return self

    def package(self, node, name, note=None):
        text = "<B>" + esc(name) + "</B>"
        if note:
            text += '<BR/><FONT POINT-SIZE="8">' + esc(note) + "</FONT>"
        self.lines.append('  {} [shape=tab, style=filled, fillcolor="{}", label=<{}>, margin="0.12,0.06"];'
                          .format(node, FILL["package"], text))
        return self

    def note(self, node, text, target=None):
        body = "<BR ALIGN=\"LEFT\"/>".join(esc(line) for line in text.split("\n")) + '<BR ALIGN="LEFT"/>'
        self.lines.append('  {} [shape=note, style=filled, fillcolor="#FFFDE8", color="#8C8C5A", fontsize=8.5, '
                          'label=<{}>];'.format(node, body))
        if target:
            self.lines.append('  {} -> {} [style=dashed, arrowhead=none, color="#8C8C5A"];'.format(node, target))
        return self

    def edge(self, a, b, **attrs):
        text = ", ".join('{}="{}"'.format(k, v) for k, v in attrs.items())
        self.lines.append("  {} -> {} [{}];".format(a, b, text))
        return self

    def realizes(self, child, parent):
        return self.edge(child, parent, style="dashed", arrowhead="empty")

    def extends(self, child, parent):
        return self.edge(child, parent, arrowhead="empty")

    def uses(self, a, b, label="", dashed=False, **extra):
        attrs = dict(arrowhead="vee")
        if label:
            attrs["label"] = " " + label + " "
        if dashed:
            attrs["style"] = "dashed"
        attrs.update(extra)
        return self.edge(a, b, **attrs)

    def composes(self, whole, part, label="", hollow=False, **extra):
        attrs = dict(dir="back", arrowtail="odiamond" if hollow else "diamond", arrowhead="none")
        if label:
            attrs["label"] = " " + label + " "
        attrs.update(extra)
        return self.edge(whole, part, **attrs)

    def above(self, user, used, label="", dashed=False):
        """Flèche de user vers used, user dessiné au-dessus (graphe de bas en haut)."""
        attrs = dict(dir="back", arrowtail="vee", arrowhead="none")
        if label:
            attrs["label"] = " " + label + " "
        if dashed:
            attrs["style"] = "dashed"
        return self.edge(used, user, **attrs)

    def invis(self, a, b):
        return self.edge(a, b, style="invis")

    def raw(self, text):
        self.lines.append("  " + text)
        return self

    def same_rank(self, *nodes):
        return self.raw("{rank=same; " + "; ".join(nodes) + ";}")

    def source(self):
        head = ['digraph G {',
                '  graph [rankdir={}, fontname="{}", nodesep={}, ranksep={}, pad=0.15, bgcolor="white"];'
                .format(self.rankdir, FONT, self.nodesep, self.ranksep),
                '  node [shape=plain, fontname="{}", fontsize=10];'.format(FONT),
                '  edge [fontname="{}", fontsize=8.5, color="#3C3C3C", arrowsize=0.8];'.format(FONT)]
        return "\n".join(head + self.lines + ["}"]) + "\n"


DIAGRAMS = {}


def diagram(function):
    DIAGRAMS[function.__name__] = function
    return function


# ---------------------------------------------------------------------- architecture

@diagram
def couches():
    d = Diagram(rankdir="TB", nodesep=0.18, ranksep=0.42)
    d.raw("compound=true;")
    clusters = [
        ("bootstrap", "bootstrap : racine de composition et programmes",
         [[("bootstrap", "bootstrap", "assemble tout")]]),
        ("adapters", "adapters : ce qui touche au monde extérieur", [
            [("cli", "cli", "routeur, contrôleurs"), ("view", "view", "vues"), ("console", "console", "questions"),
             ("local", "replica.local", "dossier local")],
            [("webdav", "replica.webdav", "WebDAV"), ("storage", "storage", "<nom>.sync"),
             ("xml", "xml", "XML durci")]]),
        ("application", "application : cas d'usage, aucune entrée-sortie", [
            [("facade", "application", "SyncFacade"), ("usecase", "usecase", "cas d'usage"),
             ("execution", "execution", "exécution du plan")],
            [("conflict", "conflict", "conflits"), ("event", "event", "événements"),
             ("store", "store", "enveloppes")]]),
        ("domain", "domain : règles du sujet, aucune dépendance sortante", [
            [("state", "state", "état"), ("tree", "tree", "arborescences"), ("change", "change", "+, =, ⊥"),
             ("filter", "filter", "exclusions"), ("profile", "profile", "profil")],
            [("port", "port", "ports"), ("action", "action", "actions"), ("rule", "rule", "table de décision"),
             ("plan", "plan", "plan")]]),
    ]
    for cluster, title, rows in clusters:
        d.raw("subgraph cluster_{} {{".format(cluster))
        d.raw('  label=<<B>{}</B>>; labeljust=l; style="rounded"; color="#8A8A8A"; fontsize=10;'.format(esc(title)))
        for row in rows:
            for node, name, note in row:
                d.package(node, name, note)
            if len(row) > 1:
                d.raw("{rank=same; " + "; ".join(node for node, _, _ in row) + ";}")
                for (a, _, _), (b, _, _) in zip(row, row[1:]):
                    d.invis(a, b)
        for upper, lower in zip(rows, rows[1:]):
            d.invis(upper[0][0], lower[0][0])
        d.raw("}")
    d.edge("bootstrap", "cli", lhead="cluster_adapters", arrowhead="vee", label=" assemble ")
    d.edge("webdav", "usecase", ltail="cluster_adapters", lhead="cluster_application", arrowhead="vee",
           label=" dépend de ")
    d.edge("store", "change", ltail="cluster_application", lhead="cluster_domain", arrowhead="vee",
           label=" dépend de ")
    return d


@diagram
def ports():
    d = Diagram(rankdir="BT", nodesep=0.3, ranksep=0.45)
    d.cls("FileStore", "FileStore", "interface", tag="accès à un côté", ops=[
        "scan(PathSpecification) : DirectoryEntry", "read(RelativePath) : InputStream",
        "write(RelativePath, FileContent, Instant) : Instant", "delete(RelativePath)",
        "createDirectory(RelativePath)"])
    d.cls("FileContent", "FileContent", "interface", tag="contenu réouvrable", ops=["open() : InputStream",
                                                                                  "size() : long"])
    d.cls("ReplicaFactory", "ReplicaFactory", "interface", tag="fabrique d'un type de côté", ops=[
        "supports(SideLocation) : boolean", "openStore(SideLocation) : FileStore",
        "changeDetector() : ChangeDetector"])
    d.cls("ChangeDetector", "ChangeDetector", "interface", tag="comparaison des dates", ops=[
        "sameDate(Instant, Instant) : boolean"])
    d.cls("ProfileRepository", "ProfileRepository", "interface", tag="dépôt des profils", ops=[
        "exists(ProfileName) : boolean", "create(Profile)", "find(ProfileName) : Optional<Profile>",
        "save(Profile)"])
    d.cls("LocalFileStore", "LocalFileStore", tag="adapters.replica.local")
    d.cls("WebDavFileStore", "WebDavFileStore", tag="adapters.replica.webdav")
    d.cls("LocalReplicaFactory", "LocalReplicaFactory", tag="adapters.replica.local")
    d.cls("WebDavReplicaFactory", "WebDavReplicaFactory", tag="adapters.replica.webdav")
    d.cls("SyncFileRepository", "SyncFileRepository", tag="adapters.storage")
    d.realizes("LocalFileStore", "FileStore").realizes("WebDavFileStore", "FileStore")
    d.realizes("LocalReplicaFactory", "ReplicaFactory").realizes("WebDavReplicaFactory", "ReplicaFactory")
    d.realizes("SyncFileRepository", "ProfileRepository")
    d.uses("ReplicaFactory", "FileStore", "ouvre", dashed=True)
    d.uses("ReplicaFactory", "ChangeDetector", "fournit", dashed=True)
    d.uses("FileStore", "FileContent", "écrit", dashed=True, constraint="false")
    d.same_rank("FileStore", "FileContent")
    d.same_rank("LocalFileStore", "WebDavFileStore", "ChangeDetector")
    d.same_rank("ReplicaFactory", "ProfileRepository")
    d.invis("ProfileRepository", "ChangeDetector")
    return d


# ---------------------------------------------------------------------- patrons

@diagram
def builder():
    d = Diagram(rankdir="TB", nodesep=0.4, ranksep=0.45)
    d.cls("Client", "CreateProfile", "class", "Director (client)", ["execute(Request) : Outcome"])
    d.cls("Mapper", "ProfileXmlMapper", "class", "client", ["read(InputStream, String) : Profile"])
    d.cls("Builder", "Profile.Builder", "class", "Builder", [
        "name(String) : Builder", "sideA(URI) : Builder", "sideB(URI) : Builder", "exclude(String) : Builder",
        "conflictPolicy(ConflictPolicy) : Builder", "registry(Registry) : Builder", "build() : Profile"])
    d.cls("Profile", "Profile", "class", "Product", ["name() : ProfileName", "sideA() : SideLocation",
                                                   "settings() : SyncSettings", "registry() : Registry",
                                                   "toBuilder() : Builder"])
    d.cls("Invalid", "InvalidProfileException", "class", tag="refus", ops=["problems() : List<String>"])
    d.uses("Client", "Builder", "construit avec")
    d.uses("Mapper", "Builder", "construit avec")
    d.uses("Builder", "Profile", "build()", dashed=True)
    d.uses("Builder", "Invalid", "tous les problèmes en une fois", dashed=True)
    return d


@diagram
def composite():
    d = Diagram(rankdir="BT", nodesep=0.35, ranksep=0.5)
    d.cls("FileNode", "FileNode", "interface", "Component", ["path() : RelativePath",
                                                           "accept(FileNodeVisitor<R>) : R"])
    d.cls("FileEntry", "FileEntry", "record", "Leaf", ["metadata() : FileMetadata"])
    d.cls("DirectoryEntry", "DirectoryEntry", "record", "Composite", ["children() : List<FileNode>"])
    d.cls("Scan", "FileStore", "interface", "Client", ["scan(PathSpecification) : DirectoryEntry"])
    d.realizes("FileEntry", "FileNode").realizes("DirectoryEntry", "FileNode")
    d.composes("DirectoryEntry", "FileNode", "enfants 0..*", constraint="false")
    d.above("Scan", "DirectoryEntry", "construit", dashed=True)
    d.cls("Change", "RegistryChange", "interface", "Component", ["path() : RelativePath"])
    d.cls("Put", "RegistryChange.Put", "record", "Leaf")
    d.cls("Remove", "RegistryChange.Remove", "record", "Leaf")
    d.cls("Batch", "RegistryChange.Batch", "record", "Composite", ["changes() : List<RegistryChange>"])
    d.cls("Registry", "Registry", "class", "Client", ["apply(RegistryChange) : Registry"])
    d.realizes("Put", "Change").realizes("Remove", "Change").realizes("Batch", "Change")
    d.composes("Batch", "Change", "1..*", constraint="false")
    d.uses("Registry", "Change", "applique", dashed=True, constraint="false")
    d.same_rank("Change", "Registry")
    d.invis("Change", "FileEntry")
    return d


@diagram
def visitor():
    d = Diagram(rankdir="BT", nodesep=0.3)
    d.cls("Visitor", "FileNodeVisitor<R>", "interface", "Visitor", ["visitFile(FileEntry) : R",
                                                                   "visitDirectory(DirectoryEntry) : R"])
    d.cls("SnapshotVisitor", "SnapshotVisitor", "class", "ConcreteVisitor", ["snapshot() : Snapshot"])
    d.cls("StatisticsVisitor", "StatisticsVisitor", "enum", "ConcreteVisitor", ["INSTANCE"])
    d.cls("FileNode", "FileNode", "interface", "Element", ["accept(FileNodeVisitor<R>) : R"])
    d.cls("FileEntry", "FileEntry", "record", "ConcreteElement", ["accept(v) : v.visitFile(this)"])
    d.cls("DirectoryEntry", "DirectoryEntry", "record", "ConcreteElement", ["accept(v) : v.visitDirectory(this)"])
    d.realizes("SnapshotVisitor", "Visitor").realizes("StatisticsVisitor", "Visitor")
    d.realizes("FileEntry", "FileNode").realizes("DirectoryEntry", "FileNode")
    d.uses("FileNode", "Visitor", "accept", dashed=True, constraint="false")
    d.cls("Snapshot", "Snapshot", "class", "client", ["of(DirectoryEntry) : Snapshot"])
    d.uses("Snapshot", "SnapshotVisitor", "utilise", dashed=True)
    return d


@diagram
def chaine():
    d = Diagram(rankdir="BT", nodesep=0.3, ranksep=0.45)
    d.cls("SyncRule", "SyncRule", "interface", "Handler", ["decide(Situation) : Optional<Decision>"])
    d.cls("Type", "TypeMismatchRule", "enum", "ConcreteHandler", ["1er maillon : fichier face", "à un dossier"])
    d.cls("Table", "DecisionTable", "enum", "ConcreteHandler", [
        "NEW_IN_A, NEW_IN_B,", "UNCHANGED_ON_BOTH_SIDES,", "NEWER_IN_A, NEWER_IN_B,", "CHANGED_ON_BOTH_SIDES,",
        "DELETED_IN_B, DELETED_IN_A,", "GONE_FROM_BOTH_SIDES"])
    d.cls("Chain", "SyncRuleChain", "class", "chaîne", ["standard() : SyncRuleChain", "decide(Situation)"])
    d.cls("Planner", "SyncPlanner", "class", "Client", ["plan(Snapshot, Snapshot, Registry)"])
    d.cls("Situation", "Situation", "record", tag="requête", ops=["status(Side) : FileStatus"])
    d.cls("Decision", "Decision", "record", tag="réponse", ops=["actions() : List<SyncAction>"])
    d.realizes("Type", "SyncRule").realizes("Table", "SyncRule").realizes("Chain", "SyncRule")
    d.composes("Chain", "SyncRule", "règles 1..*, dans l'ordre", constraint="false")
    d.uses("Planner", "Chain", "decide(situation)")
    d.uses("SyncRule", "Situation", "lit", dashed=True)
    d.uses("SyncRule", "Decision", "rend", dashed=True)
    return d


@diagram
def commande():
    d = Diagram(rankdir="BT", nodesep=0.22, ranksep=0.42)
    d.cls("SyncAction", "SyncAction", "interface", "Command", ["path() : RelativePath",
                                                             "execute(Replicas) : ActionResult"])
    upper = [("Copy", "CopyFile"), ("Delete", "DeleteFile"), ("Mkdir", "CreateDirectory"), ("Rmdir", "DeleteDirectory")]
    lower = [("Record", "RecordEntry"), ("Forget", "ForgetEntry"), ("Conflict", "Conflict")]
    for node, name in upper + lower:
        d.cls(node, name, "record", "ConcreteCommand")
        d.realizes(node, "SyncAction")
    d.cls("Keep", "KeepBothVersions", "record", "MacroCommand", ["copie la version écartée,", "puis remplace"])
    d.realizes("Keep", "SyncAction")
    d.same_rank(*[node for node, _ in upper])
    d.same_rank("Record", "Forget", "Conflict", "Keep")
    for a, b in zip([node for node, _ in upper], ["Record", "Forget", "Conflict", "Keep"]):
        d.edge(b, a, style="invis", weight="10")
    for a, b in zip(["Copy", "Delete", "Mkdir"], ["Delete", "Mkdir", "Rmdir"]):
        d.edge(a, b, style="invis", constraint="false")
    d.cls("Executor", "PlanExecutor", "class", "Invoker", ["execute(SyncPlan, Replicas, …)"])
    d.cls("Replicas", "Replicas", "record", "Receiver", ["store(Side) : FileStore"])
    d.cls("Planner", "SyncPlanner", "class", "Client", ["plan(…) : SyncPlan"])
    d.cls("Result", "ActionResult", "interface", tag="Success, Failure, Skipped")
    d.above("Executor", "SyncAction", "exécute dans l'ordre")
    d.above("Planner", "SyncAction", "crée", dashed=True)
    d.uses("SyncAction", "Replicas", "agit sur", dashed=True, constraint="false")
    d.uses("SyncAction", "Result", "rend", dashed=True, constraint="false")
    d.same_rank("SyncAction", "Replicas", "Result")
    d.edge("Replicas", "SyncAction", style="invis", constraint="false")
    d.edge("SyncAction", "Result", style="invis", constraint="false")
    d.same_rank("Planner", "Executor")
    return d


@diagram
def strategie_conflits():
    d = Diagram(rankdir="BT", nodesep=0.25, ranksep=0.45)
    d.cls("Strategy", "ConflictResolutionStrategy", "interface", "Strategy",
          ["resolve(Conflict) : Optional<SyncAction>"])
    rows = [[("Ask", "InteractiveConflictStrategy", "class", "ask"), ("Newest", "NewestWins", "enum", "newest"),
             ("Both", "KeepBoth", "class", "keep-both")],
            [("Prefer", "PreferSide", "record", "prefer-a, prefer-b"), ("Skip", "SkipConflicts", "enum", "skip")]]
    for row in rows:
        for node, name, kind, policy in row:
            d.cls(node, name, kind, "ConcreteStrategy", tag="politique " + policy)
            d.realizes(node, "Strategy")
        d.same_rank(*[node for node, _, _, _ in row])
    d.invis("Prefer", "Newest")
    d.cls("Executor", "PlanExecutor", "class", "Context", ["execute(…, strategy, …)"])
    d.cls("Choice", "ConflictStrategies", "class", tag="choix d'après la politique", ops=["forPolicy(policy, …)"])
    d.above("Executor", "Strategy", "resolve(conflit)")
    d.above("Choice", "Strategy", "choisit", dashed=True)
    return d


@diagram
def strategie_dates():
    d = Diagram(rankdir="BT", nodesep=0.35)
    d.cls("Detector", "ChangeDetector", "interface", "Strategy", ["sameDate(Instant, Instant) : boolean"])
    d.cls("Exact", "ExactDateDetector", "enum", "ConcreteStrategy", tag="côté local")
    d.cls("Second", "SecondPrecisionDateDetector", "enum", "ConcreteStrategy", tag="côté WebDAV")
    d.cls("Classifier", "StatusClassifier", "class", "Context", ["classify(Side, …) : FileStatus"])
    d.realizes("Exact", "Detector").realizes("Second", "Detector")
    d.above("Classifier", "Detector", "un par côté")
    return d


@diagram
def observateur():
    d = Diagram(rankdir="BT", nodesep=0.3, ranksep=0.45)
    d.cls("Listener", "SyncListener", "interface", "Observer", ["on(SyncEvent)"])
    d.cls("Console", "ConsoleProgressView", "class", "ConcreteObserver", ["normal(PrintStream)",
                                                                        "verbose(PrintStream)"])
    d.cls("Report", "SyncReport", "class", "ConcreteObserver", ["summary() : SyncSummary"])
    d.cls("Silent", "SilentListener", "enum", "NullObject", ["INSTANCE  (--quiet)"])
    d.cls("Executor", "PlanExecutor", "class", "Subject", ["publish(SyncEvent)", "execute(…) : Execution"])
    d.cls("Event", "SyncEvent", "interface", tag="ce qui est publié", ops=[
        "Started, StoreAccess, Retrying,", "DateNotKept, PlanReady,", "ActionDone, Finished"])
    d.cls("Logging", "LoggingFileStore", "class", tag="publie les accès aux côtés")
    d.realizes("Console", "Listener").realizes("Report", "Listener").realizes("Silent", "Listener")
    d.above("Executor", "Listener", "écouteurs 1..*")
    d.uses("Executor", "Event", "publie", dashed=True, constraint="false")
    d.above("Logging", "Executor", "publish", dashed=True)
    d.same_rank("Executor", "Event")
    return d


@diagram
def decorateur():
    d = Diagram(rankdir="BT", nodesep=0.25, ranksep=0.45)
    d.cls("FileStore", "FileStore", "interface", "Component, Subject", ["scan(…)", "read(…)", "write(…)",
                                                                     "delete(…)", "createDirectory(…)"])
    d.cls("Local", "LocalFileStore", "class", "ConcreteComponent", tag="RealSubject")
    d.cls("WebDav", "WebDavFileStore", "class", "ConcreteComponent", tag="RealSubject")
    d.cls("Decorator", "FileStoreDecorator", "abstract", "Decorator", ["delegate() : FileStore"])
    for node, name, role, tag in [("Backup", "BackupFileStore", "ConcreteDecorator", "--backup"),
                                  ("Logging", "LoggingFileStore", "ConcreteDecorator", "journal"),
                                  ("Retrying", "RetryingFileStore", "ConcreteDecorator", "reprise"),
                                  ("DryRun", "DryRunFileStore", "Proxy", "--dry-run")]:
        d.cls(node, name, "class", role, tag=tag)
        d.extends(node, "Decorator")
    d.same_rank("Backup", "Logging")
    d.same_rank("Retrying", "DryRun")
    d.invis("Retrying", "Backup")
    d.realizes("Local", "FileStore").realizes("WebDav", "FileStore").realizes("Decorator", "FileStore")
    d.composes("Decorator", "FileStore", "enveloppé 1", constraint="false")
    d.cls("Client", "Synchronize", "class", "Client", ["empile, de l'extérieur vers l'intérieur :",
                                                     "Logging( Backup ou DryRun(", "  Retrying( côté réel )))"])
    d.above("Client", "FileStore", "", dashed=True)
    return d


@diagram
def fabrique():
    d = Diagram(rankdir="BT", nodesep=0.22, ranksep=0.45)
    d.cls("Factory", "ReplicaFactory", "interface", "AbstractFactory", ["openStore(SideLocation) : FileStore",
                                                                       "changeDetector() : ChangeDetector"])
    d.cls("Store", "FileStore", "interface", "AbstractProduct")
    d.cls("Detector", "ChangeDetector", "interface", "AbstractProduct")
    d.cls("LocalF", "LocalReplicaFactory", "class", "ConcreteFactory", tag="file:")
    d.cls("WebDavF", "WebDavReplicaFactory", "class", "ConcreteFactory", tag="http:, https:")
    d.cls("LocalS", "LocalFileStore", "class", "ConcreteProduct")
    d.cls("Exact", "ExactDateDetector", "enum", "ConcreteProduct")
    d.cls("WebDavS", "WebDavFileStore", "class", "ConcreteProduct")
    d.cls("Second", "SecondPrecisionDateDetector", "enum", "ConcreteProduct")
    d.cls("Registry", "ReplicaFactories", "class", tag="registre des fabriques", ops=["factoryFor(SideLocation)"])
    d.cls("Client", "Synchronize", "class", "Client")
    d.realizes("LocalF", "Factory").realizes("WebDavF", "Factory")
    d.realizes("LocalS", "Store").realizes("WebDavS", "Store")
    d.realizes("Exact", "Detector").realizes("Second", "Detector")
    d.above("LocalF", "LocalS", "crée", dashed=True).above("LocalF", "Exact", "rend", dashed=True)
    d.above("WebDavF", "WebDavS", "crée", dashed=True).above("WebDavF", "Second", "rend", dashed=True)
    d.edge("Factory", "Registry", arrowhead="odiamond", label=" 1..* ")
    d.uses("Client", "Registry", "", constraint="false")
    d.same_rank("Client", "Registry")
    d.same_rank("Factory", "Store", "Detector")
    d.same_rank("LocalS", "Exact", "WebDavS", "Second")
    for a, b in [("LocalS", "Exact"), ("Exact", "WebDavS"), ("WebDavS", "Second")]:
        d.edge(a, b, style="invis", constraint="false")
    return d


@diagram
def facade():
    d = Diagram(rankdir="TB", nodesep=0.3)
    d.cls("NewP", "NewProfileController", "class", "Client")
    d.cls("Sync", "SyncController", "class", "Client")
    d.cls("Stat", "StatusController", "class", "Client")
    d.cls("Facade", "SyncFacade", "class", "Facade", ["createProfile(Request) : Outcome",
                                                    "synchronize(String, SyncOptions) : SyncSummary",
                                                    "status(String) : Profile"])
    d.cls("Create", "CreateProfile", "class", "sous-système")
    d.cls("Synchronize", "Synchronize", "class", "sous-système")
    d.cls("Show", "ShowStatus", "class", "sous-système")
    for node in ["NewP", "Sync", "Stat"]:
        d.uses(node, "Facade")
    for node in ["Create", "Synchronize", "Show"]:
        d.uses("Facade", node)
    return d


@diagram
def patron_methode():
    d = Diagram(rankdir="BT", nodesep=0.35)
    d.cls("Repo", "ProfileRepository", "interface", "Repository", ["exists, create, find, save"])
    d.cls("Abstract", "AbstractFileRepository<K, V>", "abstract", "AbstractClass", [
        "# store(K, V)  (patron : écriture atomique)", "# storeNew(K, V)  (patron : sans écraser)",
        "# load(K) : Optional<V>  (patron)", "# fileName(K) : String  {abstract}",
        "# write(V, OutputStream)  {abstract}", "# read(InputStream, Path) : V  {abstract}"])
    d.cls("Concrete", "SyncFileRepository", "class", "ConcreteClass", ["# fileName(ProfileName)",
                                                                     "# write(Profile, …)", "# read(…) : Profile"])
    d.cls("Mapper", "ProfileXmlMapper", "class", tag="format sync.dtd", ops=["write(Profile, OutputStream)",
                                                                         "read(InputStream, String) : Profile"])
    d.extends("Concrete", "Abstract")
    d.realizes("Concrete", "Repo")
    d.uses("Concrete", "Mapper", "délègue le format", constraint="false")
    return d


@diagram
def adaptateur():
    d = Diagram(rankdir="BT", nodesep=0.45, ranksep=0.45)
    d.cls("Target", "FileStore", "interface", "Target", ["scan, read, write, delete,", "createDirectory"])
    d.cls("Local", "LocalFileStore", "class", "Adapter")
    d.cls("WebDav", "WebDavFileStore", "class", "Adapter")
    d.cls("Files", "java.nio.file.Files", "jdk", "Adaptee")
    d.cls("Client", "WebDavClient", "class", tag="requêtes WebDAV", ops=["send(Request) : Response"])
    d.cls("Http", "java.net.http.HttpClient", "jdk", "Adaptee")
    d.realizes("Local", "Target").realizes("WebDav", "Target")
    d.above("Local", "Files", "walkFileTree, move…")
    d.above("WebDav", "Client", "PROPFIND, GET, PUT,\\nDELETE, MKCOL")
    d.above("Client", "Http", "sendAsync")
    return d


@diagram
def mvcr():
    d = Diagram(rankdir="TB", nodesep=0.25, ranksep=0.42)
    d.cls("Router", "CliRouter", "class", "Router", ["route(String, List<String>) : ExitCode"])
    d.cls("Route", "Route", "record", "Factory Method", ["controller() :", "  Function<GlobalOptions, Controller>"])
    d.cls("Controller", "Controller", "interface", "Controller", ["run(List<String>) : ExitCode"])
    d.cls("Facade", "SyncFacade", "class", "Model", tag="et le domaine derrière elle")
    d.cls("NewP", "NewProfileController", "class", "ConcreteController")
    d.cls("Sync", "SyncController", "class", "ConcreteController")
    d.cls("Stat", "StatusController", "class", "ConcreteController")
    d.cls("CView", "CreationView", "interface", "View", ["created(Profile, boolean)"])
    d.cls("SView", "StatusView", "interface", "View", ["render(Profile)"], tag="Strategy : une par --format")
    d.cls("Progress", "ConsoleProgressView", "class", "View", tag="Observer de la façade")
    d.cls("TextC", "TextCreationView", "class", tag="texte")
    d.cls("Text", "TextStatusView", "class", tag="--format text")
    d.cls("Json", "JsonStatusView", "class", tag="--format json")
    d.composes("Router", "Route", "1..*", hollow=True)
    d.uses("Route", "Controller", "fabrique", dashed=True)
    d.same_rank("Controller", "Facade")
    for node in ["NewP", "Sync", "Stat"]:
        d.edge(node, "Controller", style="dashed", arrowhead="empty", dir="forward")
        d.uses(node, "Facade", "", constraint="false")
    d.raw("Controller -> NewP [style=invis]; Controller -> Sync [style=invis]; Controller -> Stat [style=invis];")
    d.uses("NewP", "CView", "")
    d.uses("Stat", "SView", "")
    d.uses("Sync", "Progress", "", dashed=True)
    for node, parent in [("TextC", "CView"), ("Text", "SView"), ("Json", "SView")]:
        d.raw("{} -> {} [style=invis];".format(parent, node))
        d.edge(node, parent, style="dashed", arrowhead="empty", constraint="false")
    return d


@diagram
def singletons():
    d = Diagram(rankdir="LR", nodesep=0.12, ranksep=0.6)
    pairs = [("Newest", "NewestWins", "ConflictResolutionStrategy"),
             ("Skip", "SkipConflicts", "ConflictResolutionStrategy"),
             ("Exact", "ExactDateDetector", "ChangeDetector"),
             ("Second", "SecondPrecisionDateDetector", "ChangeDetector"),
             ("Silent", "SilentListener", "SyncListener"),
             ("Stats", "StatisticsVisitor", "FileNodeVisitor<Statistics>"),
             ("Type", "TypeMismatchRule", "SyncRule")]
    interfaces = {}
    for node, name, interface in pairs:
        d.cls(node, name, "enum", "Singleton", ["INSTANCE"])
        if interface not in interfaces:
            interfaces[interface] = "I" + str(len(interfaces))
            d.cls(interfaces[interface], interface, "interface")
        d.realizes(node, interfaces[interface])
    return d


@diagram
def specification():
    d = Diagram(rankdir="BT", nodesep=0.35)
    d.cls("Spec", "PathSpecification", "interface", "Specification", ["isSatisfiedBy(RelativePath) : boolean",
                                                                     "and(PathSpecification)",
                                                                     "or(PathSpecification)", "not()", "none()"])
    d.cls("Glob", "GlobSpecification", "class", "ConcreteSpecification", ["of(Collection<String>)"])
    d.cls("Settings", "SyncSettings", "record", "client", ["excluded() : PathSpecification"])
    d.cls("Store", "FileStore", "interface", "client", ["scan(PathSpecification)"])
    d.realizes("Glob", "Spec")
    d.uses("Settings", "Spec", "rend", dashed=True)
    d.uses("Store", "Spec", "ignore les chemins exclus", dashed=True)
    return d



def main(target):
    out = Path(target)
    out.mkdir(parents=True, exist_ok=True)
    for name, function in DIAGRAMS.items():
        source = out / (name + ".dot")
        source.write_text(function().source(), encoding="utf-8")
        subprocess.run(["dot", "-Tpdf", "-o", str(out / (name + ".pdf")), str(source)], check=True)
    print(len(DIAGRAMS), "diagrammes dans", out)


if __name__ == "__main__":
    main(sys.argv[1])
