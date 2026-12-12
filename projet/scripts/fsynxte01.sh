#!/bin/bash

# FONCTION : Lancement des scenarios d'acceptation S1 a S13 de FileSync
#
# PARAMETRES : Ce programme prend en parametre
#              1: le classpath de FileSync (dossier target/classes ou jar)
# (facultatif) 2: le dossier de travail des scenarios (defaut : /tmp/fsyn_scenarios)
#

#----------------------------------------------------------------------
# Programmes new-profile, sync et syncstat
#----------------------------------------------------------------------
V_Vc_Paquetage="fr.univrouen.filesync.bootstrap"
V_Vc_Classe_Profil="${V_Vc_Paquetage}.NewProfileApp"
V_Vc_Classe_Sync="${V_Vc_Paquetage}.SyncApp"
V_Vc_Classe_Stat="${V_Vc_Paquetage}.SyncStatApp"

V_N_Nb_Conforme=0
V_N_Nb_Anomalie=0
V_N_Code_Retour=0

#----------------------------------------------------------------------
# Lance une application FileSync ; sa sortie est ajoutee au journal courant
#   1: classe principale
#   2 et suivants: arguments de l'application
# Retour : code retour de l'application dans V_N_Code_Retour
#----------------------------------------------------------------------
fct_lancer()
{
  local P_E_Vc_Classe="${1}"
  shift
  java -cp "${V_Vc_Classpath}" "${P_E_Vc_Classe}" "$@" >> "${V_Vc_Journal}" 2>&1
  V_N_Code_Retour="${?}"
}

#----------------------------------------------------------------------
# Enregistre le verdict d'un controle
#   1: identifiant du scenario
#   2: libelle du controle
#   3: resultat du controle (0 = conforme)
#----------------------------------------------------------------------
fct_verdict()
{
  local P_E_Vc_Scenario="${1}"
  local P_E_Vc_Libelle="${2}"
  local P_E_N_Resultat="${3}"

  if [ "${P_E_N_Resultat}" -eq "0" ]
  then
    echo "[CONFORME] ${P_E_Vc_Scenario} : ${P_E_Vc_Libelle}"
    (( V_N_Nb_Conforme=V_N_Nb_Conforme+1 ))
  else
    echo "[ANOMALIE] ${P_E_Vc_Scenario} : ${P_E_Vc_Libelle} (journal : ${V_Vc_Journal})"
    (( V_N_Nb_Anomalie=V_N_Nb_Anomalie+1 ))
  fi
}

#----------------------------------------------------------------------
# Prepare le dossier d'un scenario (dossiers A et B vides) et s'y place
#   1: identifiant du scenario
#----------------------------------------------------------------------
fct_preparer()
{
  local P_E_Vc_Scenario="${1}"

  V_Vc_Dossier="${V_Vc_Racine}/${P_E_Vc_Scenario}"
  V_Vc_Journal="${V_Vc_Racine}/${P_E_Vc_Scenario}.log"
  mkdir -p "${V_Vc_Dossier}/A" "${V_Vc_Dossier}/B"
  cd "${V_Vc_Dossier}" || exit 2
  # Dossier d'etat ou les programmes rangent p.sync (ENF-08)
  export FILESYNC_HOME="${V_Vc_Dossier}/etat"
}

#----------------------------------------------------------------------
# Ecrit un fichier avec un contenu et une date de modification donnes
#   1: chemin du fichier
#   2: contenu
#   3: date de modification (format accepte par touch -d)
#----------------------------------------------------------------------
fct_ecrire()
{
  local P_E_Vc_Fichier="${1}"
  local P_E_Vc_Contenu="${2}"
  local P_E_Vc_Date="${3}"

  mkdir -p "$(dirname "${P_E_Vc_Fichier}")"
  echo "${P_E_Vc_Contenu}" > "${P_E_Vc_Fichier}"
  touch -d "${P_E_Vc_Date}" "${P_E_Vc_Fichier}"
}

#----------------------------------------------------------------------
# Indique si un contenu existe encore dans des dossiers (sauvegardes comprises)
#   1: contenu recherche
#   2 et suivants: dossiers a parcourir
# Retour : 0 si le contenu est retrouve
#----------------------------------------------------------------------
fct_contenu_present()
{
  local P_E_Vc_Contenu="${1}"
  shift
  grep -rqsF -- "${P_E_Vc_Contenu}" "$@"
}

#----------------------------------------------------------------------
# Envoie une requete au serveur WebDAV ; les identifiants passent par le
# fichier de configuration de curl, jamais par la ligne de commande
#   1 et suivants: arguments de curl
# Retour : code HTTP sur la sortie standard
#----------------------------------------------------------------------
fct_curl()
{
  curl -s -K "${V_Vc_Config_Curl}" -o /dev/null -w '%{http_code}' "$@"
}

#----------------------------------------------------------------------
# Lit le contenu d'un fichier du serveur WebDAV
#   1: URL du fichier
#----------------------------------------------------------------------
fct_curl_contenu()
{
  local P_E_Vc_Url="${1}"
  curl -s -K "${V_Vc_Config_Curl}" "${P_E_Vc_Url}"
}

#----------------------------------------------------------------------
# Lit la date de modification (en-tete Last-Modified) d'un fichier du serveur
#   1: URL du fichier
#----------------------------------------------------------------------
fct_curl_date()
{
  local P_E_Vc_Url="${1}"
  curl -s -K "${V_Vc_Config_Curl}" -I "${P_E_Vc_Url}" | grep -i '^last-modified:' | cut -d' ' -f2- | tr -d '\r'
}

#----------------------------------------------------------------------
# Controle des parametres et de l'environnement
#----------------------------------------------------------------------
if [ "${#}" -lt "1" ]
then
  echo "Usage : ${0} <classpath> [dossier-de-travail]"
  exit 1
fi

if [ ! -e "${1}" ]
then
  echo "Classpath introuvable : ${1}"
  exit 1
fi

if ! command -v java > /dev/null 2>&1
then
  echo "Commande java introuvable"
  exit 1
fi

V_Vc_Classpath="$(cd "$(dirname "${1}")" && pwd)/$(basename "${1}")"
V_Vc_Racine="${2:-/tmp/fsyn_scenarios}"

if [ "${V_Vc_Racine}" = "cible" ] || [ "${V_Vc_Racine}" = "actuelle" ]
then
  echo "Le parametre de version a disparu au lot 4 : le deuxieme parametre est le dossier de travail"
  exit 1
fi

#----------------------------------------------------------------------
# Dossier de travail : recree a chaque lancement, jamais un dossier etranger
#----------------------------------------------------------------------
if [ -d "${V_Vc_Racine}" ]
then
  if [ -f "${V_Vc_Racine}/.fsyn_scenarios" ]
  then
    rm -rf "${V_Vc_Racine}"
  elif [ -n "$(ls -A "${V_Vc_Racine}")" ]
  then
    echo "Le dossier ${V_Vc_Racine} n'est pas vide : choisir un dossier vide ou absent"
    exit 1
  fi
fi
mkdir -p "${V_Vc_Racine}" || exit 1
touch "${V_Vc_Racine}/.fsyn_scenarios"

# Reponses vides aux eventuelles questions de conflit (conflit ignore)
V_Vc_Reponses="${V_Vc_Racine}/reponses_vides.txt"
for V_N_Ligne in $(seq 1 50)
do
  echo "" >> "${V_Vc_Reponses}"
done

echo "Scenarios FileSync du $(date +%F) - classpath : ${V_Vc_Classpath}"

#----------------------------------------------------------------------
# S1 - Premier sync : meme fichier des deux cotes, B plus recent
#----------------------------------------------------------------------
fct_preparer "S01"
fct_ecrire "A/notes.txt" "version A (ancienne)" "2025-01-01 10:00"
fct_ecrire "B/notes.txt" "version B (recente)" "2025-06-01 10:00"
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_contenu_present "version B (recente)" A B
fct_verdict "S01" "la version recente de B n'est pas perdue" "${?}"

#----------------------------------------------------------------------
# S2 - Sous-dossier et dossier vide presents seulement dans A
#----------------------------------------------------------------------
fct_preparer "S02"
fct_ecrire "A/docs/sub/x.txt" "x" "2025-01-01 10:00"
mkdir -p "A/vide"
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
[ -f "B/docs/sub/x.txt" ] && [ -d "B/vide" ]
fct_verdict "S02" "sous-dossier et dossier vide propages dans B" "${?}"

#----------------------------------------------------------------------
# S3 - Vrai conflit : fichier modifie dans A et dans B depuis le dernier sync
#----------------------------------------------------------------------
fct_preparer "S03"
fct_ecrire "A/f.txt" "base" "2025-01-01 10:00"
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_ecrire "A/f.txt" "modif A (importante)" "2027-01-01 10:00"
fct_ecrire "B/f.txt" "modif B" "2027-01-02 10:00"
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_contenu_present "modif A (importante)" A B && fct_contenu_present "modif B" A B
fct_verdict "S03" "aucune des deux versions en conflit n'est perdue" "${?}"

#----------------------------------------------------------------------
# S4 - Fichier supprime dans A puis modifie dans B
#----------------------------------------------------------------------
fct_preparer "S04"
fct_ecrire "A/g.txt" "base" "2025-01-01 10:00"
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
rm -f "A/g.txt"
fct_ecrire "B/g.txt" "modif importante dans B" "2027-01-01 10:00"
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_contenu_present "modif importante dans B" A B
fct_verdict "S04" "la modification faite dans B n'est pas supprimee" "${?}"

#----------------------------------------------------------------------
# S5 - Conflit sans terminal (entree standard fermee)
#----------------------------------------------------------------------
fct_preparer "S05"
fct_ecrire "A/f.txt" "base" "2025-01-01 10:00"
for V_N_Num in 1 2 3 4 5
do
  fct_ecrire "A/z${V_N_Num}.txt" "autre" "2025-01-01 10:00"
done
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_ecrire "A/f.txt" "modif A" "2027-01-01 10:00"
fct_ecrire "B/f.txt" "modif B" "2027-01-02 10:00"
for V_N_Num in 1 2 3 4 5
do
  fct_ecrire "A/z${V_N_Num}.txt" "modif z" "2027-01-03 10:00"
done
fct_lancer "${V_Vc_Classe_Sync}" p < /dev/null
V_N_Code_Sync="${V_N_Code_Retour}"
V_N_Nb_Propages=$(grep -lxF -- "modif z" B/z*.txt 2> /dev/null | wc -l)
[ "${V_N_Nb_Propages}" -eq "5" ]
fct_verdict "S05" "les autres fichiers sont synchronises malgre le conflit" "${?}"
[ "${V_N_Code_Sync}" -ne "0" ]
fct_verdict "S05" "code retour non nul quand un conflit reste non resolu" "${?}"

#----------------------------------------------------------------------
# S6 - Modification d'un seul cote : contenu et date propages
#----------------------------------------------------------------------
fct_preparer "S06"
fct_ecrire "A/h.txt" "base" "2025-01-01 10:00"
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_ecrire "A/h.txt" "modif A seulement" "2027-01-01 10:00"
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
grep -qsxF -- "modif A seulement" "B/h.txt"
fct_verdict "S06" "contenu propage dans B" "${?}"
[ "$(date -r "A/h.txt" +%s%3N)" = "$(date -r "B/h.txt" +%s%3N 2> /dev/null)" ]
fct_verdict "S06" "meme date de modification dans A et B" "${?}"

#----------------------------------------------------------------------
# S7 - Codes retour et validation des dossiers d'un profil
#----------------------------------------------------------------------
fct_preparer "S07"
fct_lancer "${V_Vc_Classe_Sync}" profil_inexistant < /dev/null
[ "${V_N_Code_Retour}" -ne "0" ]
fct_verdict "S07" "code retour non nul pour un profil inexistant" "${?}"
fct_lancer "${V_Vc_Classe_Profil}" un_seul_argument
[ "${V_N_Code_Retour}" -ne "0" ]
fct_verdict "S07" "code retour non nul pour des arguments invalides" "${?}"
fct_lancer "${V_Vc_Classe_Profil}" p2 "${V_Vc_Dossier}/inexistant/A" "${V_Vc_Dossier}/inexistant/B"
fct_lancer "${V_Vc_Classe_Stat}" p2
[ "${V_N_Code_Retour}" -ne "0" ]
fct_verdict "S07" "profil vers des dossiers inexistants refuse" "${?}"

#----------------------------------------------------------------------
# S8 - Nom de profil qui sort du dossier des profils
#----------------------------------------------------------------------
fct_preparer "S08"
fct_lancer "${V_Vc_Classe_Profil}" "../../evasion" A B
[ "${V_N_Code_Retour}" -ne "0" ]
fct_verdict "S08" "nom de profil invalide refuse" "${?}"
[ -z "$(find "${V_Vc_Racine}" -name 'evasion*' -print -quit)" ]
fct_verdict "S08" "aucun fichier ecrit hors du dossier d'etat" "${?}"

#----------------------------------------------------------------------
# S9 - Registre contenant une entite externe (XXE), ecrit dans p.sync
#----------------------------------------------------------------------
fct_preparer "S09"
echo "CONTENU-SECRET-LOCAL" > "${V_Vc_Racine}/secret.txt"
fct_lancer "${V_Vc_Classe_Profil}" p A B
V_Vc_Entite="<!ENTITY xxe SYSTEM \"file://${V_Vc_Racine}/secret.txt\">"
mkdir -p "${FILESYNC_HOME}"
{
  echo '<?xml version="1.0"?>'
  echo "<!DOCTYPE sync [ ${V_Vc_Entite} ]>"
  echo "<sync version=\"2\"><profile><name>p</name>"
  echo "<side id=\"A\">file://${V_Vc_Dossier}/A</side><side id=\"B\">file://${V_Vc_Dossier}/B</side></profile>"
  echo '<registry><entry date-a="2025-01-01T10:00:00Z" date-b="2025-01-01T10:00:00Z">&xxe;</entry></registry></sync>'
} > "${FILESYNC_HOME}/p.sync"
fct_lancer "${V_Vc_Classe_Stat}" p
! grep -qsF -- "CONTENU-SECRET-LOCAL" "${V_Vc_Journal}"
fct_verdict "S09" "aucune entite externe resolue a la lecture du registre" "${?}"

#----------------------------------------------------------------------
# S10 - syncstat nominal (journal separe pour ne lire que sa sortie)
#----------------------------------------------------------------------
fct_preparer "S10"
fct_ecrire "A/a.txt" "a" "2025-01-01 10:00"
fct_lancer "${V_Vc_Classe_Profil}" p A B
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
V_Vc_Journal="${V_Vc_Racine}/S10_stat.log"
fct_lancer "${V_Vc_Classe_Stat}" p
[ "${V_N_Code_Retour}" -eq "0" ] && grep -qsF -- "a.txt" "${V_Vc_Journal}"
fct_verdict "S10" "syncstat affiche le profil et son registre" "${?}"

#----------------------------------------------------------------------
# S11 - Profil recree sous le meme nom vers d'autres dossiers
#----------------------------------------------------------------------
fct_preparer "S11"
fct_ecrire "A1/f.txt" "f v1" "2025-01-01 10:00"
mkdir -p "B1" "B2"
fct_lancer "${V_Vc_Classe_Profil}" p A1 B1
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_ecrire "A2/f.txt" "precieux" "2025-01-01 10:00"
fct_lancer "${V_Vc_Classe_Profil}" p A2 B2
fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
fct_contenu_present "precieux" A2 B2
fct_verdict "S11" "le fichier de A2 n'est pas supprime par l'ancien registre" "${?}"

#----------------------------------------------------------------------
# S12 et S13 - Cote B sur un serveur WebDAV (ignores sans FSYN_WEBDAV_URL)
#   FSYN_WEBDAV_URL : URL d'une collection existante du serveur
#   FILESYNC_WEBDAV_USER et FILESYNC_WEBDAV_PASSWORD : identifiants eventuels
#   Serveur local possible, depuis le dossier projet/ :
#     java src/test/java/fr/univrouen/filesync/testsupport/WebDavTestServer.java /tmp/dav 8765
#     puis FSYN_WEBDAV_URL=http://127.0.0.1:8765/
#   S13 prolonge S12 : meme dossier, meme journal (S12.log)
#----------------------------------------------------------------------
if [ -z "${FSYN_WEBDAV_URL}" ]
then
  echo "[IGNORE]   S12, S13 : FSYN_WEBDAV_URL non defini"
elif ! command -v curl > /dev/null 2>&1
then
  echo "[IGNORE]   S12, S13 : commande curl introuvable"
else
  V_Vc_Config_Curl="${V_Vc_Racine}/curl.cfg"
  ( umask 077 ; : > "${V_Vc_Config_Curl}" )
  if [ -n "${FILESYNC_WEBDAV_USER}" ]
  then
    # Antislash et guillemet proteges pour le format du fichier de configuration de curl
    V_Vc_Identifiants="$(printf '%s:%s' "${FILESYNC_WEBDAV_USER}" "${FILESYNC_WEBDAV_PASSWORD}" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g')"
    printf 'user = "%s"\n' "${V_Vc_Identifiants}" > "${V_Vc_Config_Curl}"
    V_Vc_Identifiants=""
  fi

  # S12 - fichier local publie sur le serveur WebDAV
  fct_preparer "S12"
  V_Vc_Url_B="${FSYN_WEBDAV_URL%/}/fsyn-s12-$(date +%s)/"
  V_Vc_Code_Http=$(fct_curl -X MKCOL "${V_Vc_Url_B}")
  echo "MKCOL ${V_Vc_Url_B} : ${V_Vc_Code_Http}" >> "${V_Vc_Journal}"
  fct_ecrire "A/w.txt" "publie depuis A" "2025-01-01 10:00"
  fct_lancer "${V_Vc_Classe_Profil}" p A "${V_Vc_Url_B}"
  fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
  [ "$(fct_curl_contenu "${V_Vc_Url_B}w.txt")" = "publie depuis A" ]
  fct_verdict "S12" "fichier local publie sur le serveur WebDAV" "${?}"

  # S13 - modification faite sur le serveur, rapatriee avec sa date
  sleep 2
  echo "modifie sur le serveur" > "${V_Vc_Racine}/s13.txt"
  V_Vc_Code_Http=$(fct_curl -T "${V_Vc_Racine}/s13.txt" "${V_Vc_Url_B}w.txt")
  echo "PUT w.txt : ${V_Vc_Code_Http}" >> "${V_Vc_Journal}"
  fct_lancer "${V_Vc_Classe_Sync}" p < "${V_Vc_Reponses}"
  grep -qsxF -- "modifie sur le serveur" "A/w.txt"
  fct_verdict "S13" "modification du serveur rapatriee dans A" "${?}"
  V_Vc_Date_Serveur="$(fct_curl_date "${V_Vc_Url_B}w.txt")"
  [ -n "${V_Vc_Date_Serveur}" ] && [ "$(date -r "A/w.txt" +%s 2> /dev/null)" = "$(date -d "${V_Vc_Date_Serveur}" +%s)" ]
  fct_verdict "S13" "date du serveur reportee sur la copie locale" "${?}"

  V_Vc_Code_Http=$(fct_curl -X DELETE "${V_Vc_Url_B}")
  echo "DELETE ${V_Vc_Url_B} : ${V_Vc_Code_Http}" >> "${V_Vc_Journal}"
  rm -f "${V_Vc_Config_Curl}"
fi

#----------------------------------------------------------------------
# Bilan : code retour 0 si tous les controles sont conformes
#----------------------------------------------------------------------
echo "Bilan : ${V_N_Nb_Conforme} controle(s) conforme(s), ${V_N_Nb_Anomalie} anomalie(s)"
echo "Journaux : ${V_Vc_Racine}"

if [ "${V_N_Nb_Anomalie}" -eq "0" ]
then
  exit 0
else
  exit 1
fi
