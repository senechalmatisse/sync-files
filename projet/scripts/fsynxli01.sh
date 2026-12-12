#!/bin/bash

# FONCTION : Production des livrables de FileSync  :
#            diagrammes UML et annexe du rapport, rapport.pdf, Javadoc complete
#            (dossier javadoc/, doclint sans avertissement) et archive
#            projet-al-<nom1>[-<nom2>].zip, qui contient un dossier du meme nom
#            avec README.md, LICENSE, rapport.pdf, javadoc/, les sources du projet
#            (projet/) et celles du rapport (rapport/).
#
# PARAMETRES : Ce programme prend en parametre
#              1: le nom du premier auteur, en minuscules et sans accent
# (facultatif) 2: le nom du second auteur, en minuscules et sans accent
#

#----------------------------------------------------------------------
# Dossiers : le projet Maven, la racine du depot, le rapport
#----------------------------------------------------------------------
V_Vc_Projet="$(cd "$(dirname "${0}")/.." && pwd)"
V_Vc_Racine="$(dirname "${V_Vc_Projet}")"
V_Vc_Rapport="${V_Vc_Racine}/rapport"
V_Vc_Build="${V_Vc_Rapport}/build"
V_Vc_Javadoc="${V_Vc_Racine}/javadoc"
V_Vc_Paquetage="fr.univrouen.filesync"

#----------------------------------------------------------------------
# Mise en page du rapport (pandoc et xelatex)
#----------------------------------------------------------------------
V_Vc_Titre_Pdf="FileSync : rapport d'architecture"
V_Vc_Auteur_Pdf="Matisse SENECHAL"

V_N_Nb_Etape=0

#----------------------------------------------------------------------
# Affiche une erreur et arrete le script
#   1: message
#----------------------------------------------------------------------
fct_erreur()
{
  local P_E_Vc_Message="${1}"

  echo "[ERREUR] ${P_E_Vc_Message}" >&2
  exit 1
}

#----------------------------------------------------------------------
# Annonce une etape
#   1: libelle de l'etape
#----------------------------------------------------------------------
fct_etape()
{
  local P_E_Vc_Libelle="${1}"

  (( V_N_Nb_Etape=V_N_Nb_Etape+1 ))
  echo "$(date +%H:%M:%S) etape ${V_N_Nb_Etape} : ${P_E_Vc_Libelle}"
}

#----------------------------------------------------------------------
# Verifie qu'une commande est installee
#   1: nom de la commande
#----------------------------------------------------------------------
fct_verifier_outil()
{
  local P_E_Vc_Outil="${1}"

  if [ -z "$(command -v "${P_E_Vc_Outil}")" ]
  then
    fct_erreur "commande introuvable : ${P_E_Vc_Outil}"
  fi
}

#----------------------------------------------------------------------
# Verifie un nom d'auteur : minuscules, sans accent, tiret permis
#   1: nom de l'auteur
#----------------------------------------------------------------------
fct_verifier_nom()
{
  local P_E_Vc_Nom="${1}"

  if [ -z "$(echo "${P_E_Vc_Nom}" | grep -E '^[a-z]+(-[a-z]+)*$')" ]
  then
    fct_erreur "nom d'auteur invalide : '${P_E_Vc_Nom}' (minuscules sans accent, ex. : senechal)"
  fi
}

#----------------------------------------------------------------------
# Controle des parametres et des outils
#----------------------------------------------------------------------
if [ "${#}" -lt "1" ] || [ "${#}" -gt "2" ]
then
  fct_erreur "usage : ${0} nom1 [nom2]"
fi
fct_verifier_nom "${1}"
V_Vc_Nom_Archive="projet-al-${1}"
if [ "${#}" -eq "2" ]
then
  fct_verifier_nom "${2}"
  V_Vc_Nom_Archive="${V_Vc_Nom_Archive}-${2}"
fi

if [ ! -f "${V_Vc_Projet}/pom.xml" ] || [ ! -f "${V_Vc_Rapport}/rapport.md" ]
then
  fct_erreur "depot incomplet : ${V_Vc_Projet}/pom.xml ou ${V_Vc_Rapport}/rapport.md absent"
fi

for V_Vc_Outil in python3 dot mmdc pandoc xelatex javadoc zip unzip
do
  fct_verifier_outil "${V_Vc_Outil}"
done

rm -rf "${V_Vc_Build}"
mkdir -p "${V_Vc_Build}/diag"

#----------------------------------------------------------------------
# Diagrammes de classes (Graphviz) et de sequence (mermaid)
#----------------------------------------------------------------------
fct_etape "diagrammes UML"
python3 -I "${V_Vc_Rapport}/diagrammes.py" "${V_Vc_Build}/diag"
if [ "${?}" -ne "0" ]
then
  fct_erreur "diagrammes de classes non produits"
fi

# Chromium refuse de tourner sous root sans cette option
V_Vc_Option_Navigateur=""
if [ "$(id -u)" -eq "0" ]
then
  echo '{"args":["--no-sandbox"]}' > "${V_Vc_Build}/navigateur.json"
  V_Vc_Option_Navigateur="${V_Vc_Build}/navigateur.json"
fi

for V_Vc_Sequence in "${V_Vc_Rapport}"/sequence_*.mmd
do
  V_Vc_Sortie="${V_Vc_Build}/diag/$(basename "${V_Vc_Sequence}" .mmd).pdf"
  if [ -n "${V_Vc_Option_Navigateur}" ]
  then
    mmdc -q -p "${V_Vc_Option_Navigateur}" -c "${V_Vc_Rapport}/mermaid.json" \
      -i "${V_Vc_Sequence}" -o "${V_Vc_Sortie}" --pdfFit
  else
    mmdc -q -c "${V_Vc_Rapport}/mermaid.json" -i "${V_Vc_Sequence}" -o "${V_Vc_Sortie}" --pdfFit
  fi
  if [ ! -s "${V_Vc_Sortie}" ]
  then
    fct_erreur "diagramme de sequence non produit : ${V_Vc_Sequence}"
  fi
done

#----------------------------------------------------------------------
# Annexe : entites par paquetage, tirees de la Javadoc du code
#----------------------------------------------------------------------
fct_etape "annexe des entites"
python3 -I "${V_Vc_Rapport}/entites.py" "${V_Vc_Projet}/src/main/java" "${V_Vc_Build}/annexe.md"
if [ "${?}" -ne "0" ]
then
  fct_erreur "annexe non produite (une entite sans Javadoc ?)"
fi

#----------------------------------------------------------------------
# Rapport PDF
#----------------------------------------------------------------------
fct_etape "rapport.pdf"
(
  cd "${V_Vc_Rapport}" || exit 1
  pandoc rapport.md "${V_Vc_Build}/annexe.md" \
    --output="${V_Vc_Build}/rapport.pdf" \
    --pdf-engine=xelatex \
    --include-in-header=entete.tex \
    --include-before-body=titre.tex \
    --lua-filter=filtres.lua \
    --number-sections \
    --toc \
    --toc-depth=2 \
    --highlight-style=tango \
    --variable=documentclass:article \
    --variable=fontsize:11pt \
    --variable=geometry:a4paper \
    --variable=geometry:hmargin=2.3cm \
    --variable=geometry:vmargin=2.4cm \
    --variable=geometry:headheight=14pt \
    --variable=colorlinks:true \
    --variable=linkcolor:titre \
    --variable=urlcolor:titre \
    --variable=toccolor:black \
    --variable="title-meta:${V_Vc_Titre_Pdf}" \
    --variable="author-meta:${V_Vc_Auteur_Pdf}"
)
if [ "${?}" -ne "0" ] || [ ! -s "${V_Vc_Build}/rapport.pdf" ]
then
  fct_erreur "rapport non produit"
fi
cp "${V_Vc_Build}/rapport.pdf" "${V_Vc_Racine}/rapport.pdf"

#----------------------------------------------------------------------
# Javadoc de toute l'application : doclint complet, aucun avertissement admis
#----------------------------------------------------------------------
fct_etape "javadoc"
rm -rf "${V_Vc_Javadoc}"
javadoc -quiet -Xdoclint:all -Werror -notimestamp \
  -encoding UTF-8 -docencoding UTF-8 -charset UTF-8 \
  -overview "${V_Vc_Projet}/src/main/javadoc/overview.html" \
  -windowtitle "FileSync" -doctitle "FileSync : API" \
  -sourcepath "${V_Vc_Projet}/src/main/java" \
  -subpackages "${V_Vc_Paquetage}" \
  -d "${V_Vc_Javadoc}"
if [ "${?}" -ne "0" ] || [ ! -f "${V_Vc_Javadoc}/index.html" ]
then
  fct_erreur "javadoc non produite ou avec des avertissements"
fi

#----------------------------------------------------------------------
# Archive projet-al-<nom1>[-<nom2>].zip, sans fichier produit par un build
#----------------------------------------------------------------------
fct_etape "archive ${V_Vc_Nom_Archive}.zip"
V_Vc_Depot="${V_Vc_Build}/archive/${V_Vc_Nom_Archive}"
mkdir -p "${V_Vc_Depot}/projet" "${V_Vc_Depot}/rapport"
cp -r "${V_Vc_Racine}/README.md" "${V_Vc_Racine}/LICENSE" "${V_Vc_Racine}/.gitignore" \
  "${V_Vc_Racine}/rapport.pdf" "${V_Vc_Javadoc}" "${V_Vc_Depot}/"
cp -r "${V_Vc_Projet}/pom.xml" "${V_Vc_Projet}/.mvn" "${V_Vc_Projet}/scripts" "${V_Vc_Projet}/src" \
  "${V_Vc_Depot}/projet/"
cp "${V_Vc_Rapport}"/*.md "${V_Vc_Rapport}"/*.mmd "${V_Vc_Rapport}"/*.json "${V_Vc_Rapport}"/*.py \
  "${V_Vc_Rapport}"/*.tex "${V_Vc_Rapport}"/*.lua "${V_Vc_Depot}/rapport/"

V_Vc_Zip="${V_Vc_Racine}/${V_Vc_Nom_Archive}.zip"
rm -f "${V_Vc_Zip}"
(
  cd "${V_Vc_Build}/archive" || exit 1
  zip -q -r -X "${V_Vc_Zip}" "${V_Vc_Nom_Archive}"
)
if [ "${?}" -ne "0" ] || [ ! -s "${V_Vc_Zip}" ]
then
  fct_erreur "archive non produite"
fi
rm -rf "${V_Vc_Build}/archive"

V_N_Nb_Fichier="$(unzip -Z1 "${V_Vc_Zip}" | grep -c -v '/$')"
echo "Livrables produits :"
echo "  ${V_Vc_Racine}/rapport.pdf"
echo "  ${V_Vc_Javadoc}/index.html"
echo "  ${V_Vc_Zip} (${V_N_Nb_Fichier} fichiers)"
exit 0
