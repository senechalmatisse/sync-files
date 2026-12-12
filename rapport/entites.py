"""Annexe du rapport : la liste des entités par paquetage, avec la responsabilité de chacune.

La responsabilité est la première phrase de la Javadoc de l'entité : l'annexe suit le code.
Usage : python3 -I entites.py <dossier src/main/java> <fichier Markdown produit>
"""
import html
import re
import sys
from pathlib import Path

TYPE = re.compile(r"^(?P<indent>\s*)(?P<mods>(?:(?:public|protected|private|static|final|sealed|non-sealed|abstract)"
                  r"\s+)*)(?P<kind>class|interface|enum|record|@interface)\s+(?P<name>[A-Z][A-Za-z0-9_]*)")
KINDS = {"class": "classe", "interface": "interface", "enum": "énumération", "record": "record",
         "@interface": "annotation"}
PREFIX = "fr.univrouen.filesync"


def first_sentence(javadoc):
    text = []
    for line in javadoc.split("\n"):
        line = line.strip()
        line = re.sub(r"^/\*\*", "", line)
        line = re.sub(r"\*/$", "", line)
        line = re.sub(r"^\*", "", line).strip()
        if line.startswith("@"):
            break
        text.append(line)
    body = " ".join(part for part in text if part)
    codes = []

    def keep(fragment):
        codes.append(fragment)
        return "\x00" + str(len(codes) - 1) + "\x00"

    body = re.sub(r"\{@(?:code|literal) ([^{}]*)\}", lambda m: keep("`" + m.group(1).strip() + "`"), body)
    body = re.sub(r"\{@link(?:plain)? ([^{}\s]+)(?: [^{}]*)?\}",
                  lambda m: keep("`" + m.group(1).replace("#", ".").lstrip(".") + "`"), body)
    body = re.sub(r"<[^>]+>", " ", body)
    body = html.unescape(body)
    body = re.sub("\x00(\\d+)\x00", lambda m: html.unescape(codes[int(m.group(1))]), body)
    # les identifiants du document de revue (EF-01, constat ARC-04…) n'ont pas de sens dans le rapport
    prefix = r"(?:EF|ENF|SOL|BUG|ARC|PAT|SUJ|MVC|CONV|DEP|VER)-\d+"
    ids = r"(?:constats?\s+)?" + prefix + r"(?:,\s*" + prefix + r")*"
    body = re.sub(r"\s*\(" + ids + r"\)", "", body)
    body = re.sub(r",\s*" + ids, "", body)
    body = re.sub(r"\s+", " ", body).strip()
    # première phrase : jusqu'au premier point suivi d'une espace, hors d'un fragment de code
    inside = False
    for index, char in enumerate(body):
        if char == "`":
            inside = not inside
        elif char == "." and not inside and (index + 1 == len(body) or body[index + 1] == " "):
            return body[:index + 1]
    return body


def entities(source_root):
    found = {}
    for path in sorted(Path(source_root).rglob("*.java")):
        if path.name == "package-info.java":
            continue
        package = ".".join(path.relative_to(source_root).parent.parts)
        lines = path.read_text(encoding="utf-8").split("\n")
        stack = []   # (profondeur d'indentation, nom) des types englobants
        comment = None
        collecting = None
        for line in lines:
            stripped = line.strip()
            if collecting is not None:
                collecting.append(line)
                if "*/" in stripped:
                    comment = "\n".join(collecting)
                    collecting = None
                continue
            if stripped.startswith("/**"):
                if "*/" in stripped:
                    comment = stripped
                else:
                    collecting = [line]
                continue
            if stripped.startswith("@") and not stripped.startswith("@interface"):
                continue   # annotation de la déclaration : le commentaire reste attaché
            match = TYPE.match(line)
            if match:
                indent = len(match.group("indent"))
                while stack and stack[-1][0] >= indent:
                    stack.pop()
                name = ".".join([n for _, n in stack] + [match.group("name")])
                mods = match.group("mods")
                kind = KINDS[match.group("kind")]
                if "abstract" in mods and kind == "classe":
                    kind = "classe abstraite"
                if kind == "classe" and re.search(r"extends \w*(Exception|Error)\b", line):
                    kind = "exception"
                visibility = "privée" if "private" in mods else ""
                responsibility = first_sentence(comment) if comment else ""
                found.setdefault(package, []).append((name, kind, visibility, responsibility))
                stack.append((indent, match.group("name")))
            if stripped and not stripped.startswith("//"):
                comment = None
    return found


def markdown(found):
    out = []
    total = 0
    for package in sorted(found):
        items = found[package]
        total += len(items)
        out.append("### `" + package.replace(PREFIX, "…", 1) + "` {-}\n")
        out.append("| Entité | Nature | Responsabilité |")
        out.append("|:" + "-" * 30 + "|:" + "-" * 14 + "|:" + "-" * 55 + "|")
        for name, kind, visibility, responsibility in items:
            nature = kind + (" (" + visibility + ")" if visibility else "")
            if not responsibility:
                raise SystemExit("Entité sans Javadoc : " + package + "." + name)
            out.append("| `" + name + "` | " + nature + " | " + responsibility.replace("|", "\\|") + " |")
        out.append("")
    return "::: petit\n\n" + "\n".join(out) + "\n:::", total


def main(source_root, target):
    text, total = markdown(entities(source_root))
    Path(target).write_text(text + "\n", encoding="utf-8")
    print(total, "entités dans", target)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
