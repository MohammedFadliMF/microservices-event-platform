#!/bin/bash

# ============================================================
# Script d'export de code - Microservices Event Platform
# ============================================================

PROJECT_NAME=$(basename "$(pwd)")
OUTPUT_DIR="/e/CODES/backend"
OUTPUT="${OUTPUT_DIR}/${PROJECT_NAME}-$(date +"%Y-%m-%d_%H-%M").txt"

mkdir -p "$OUTPUT_DIR"
> "$OUTPUT"

# Dossiers a exclure
EXCLUDE_DIRS="target|.git|.idea|.mvn|build|node_modules"

# Liste des microservices disponibles
SERVICES=("config-service" "discovery-service" "event-service" "gateway-service" "payment-service" "ticket-service")

# ============================================================
# Menu principal
# ============================================================
echo ""
echo "============================================================"
echo "   Export Code - Microservices Event Platform"
echo "============================================================"
echo ""
echo "Que veux-tu exporter ?"
echo ""
echo "  1) Tout le projet (tous les microservices)"
echo "  2) Un ou plusieurs microservices"
echo "  3) Des fichiers specifiques (ex: UserController.java)"
echo "  4) Des dossiers specifiques (ex: controller,service)"
echo ""
read -p "Ton choix [1-4]: " choice
echo ""

FILES=""

# ============================================================
# Option 1 : Tout le projet
# ============================================================
if [[ "$choice" == "1" ]]; then
    echo "Copie de TOUT le projet..."
    echo ""

    # Inclure les fichiers racine utiles
    for root_file in pom.xml docker-compose.yml .env; do
        if [[ -f "$root_file" ]]; then
            FILES+="$root_file "
        fi
    done

    # Inclure tous les src/ de chaque service + leur pom.xml
    for service in "${SERVICES[@]}"; do
        if [[ -d "$service" ]]; then
            echo "  OK $service"
            if [[ -f "$service/pom.xml" ]]; then
                FILES+="$service/pom.xml "
            fi
            found=$(find "$service/src" -type f 2>/dev/null | grep -Ev "/($EXCLUDE_DIRS)/")
            FILES+="$found "
        fi
    done

# ============================================================
# Option 2 : Microservices specifiques
# ============================================================
elif [[ "$choice" == "2" ]]; then
    echo "Services disponibles :"
    for i in "${!SERVICES[@]}"; do
        echo "   $((i+1))) ${SERVICES[$i]}"
    done
    echo ""
    echo "Exemple : event-service,payment-service  (ou 'all' pour tous)"
    read -p "Entre les noms des services : " input
    echo ""

    if [[ "$input" == "all" ]]; then
        SELECTED_SERVICES=("${SERVICES[@]}")
    else
        IFS=',' read -ra SELECTED_SERVICES <<< "$input"
    fi

    for service in "${SELECTED_SERVICES[@]}"; do
        service=$(echo "$service" | xargs)

        if [[ -d "$service" ]]; then
            echo "  Ajout du service : $service"
            if [[ -f "$service/pom.xml" ]]; then
                FILES+="$service/pom.xml "
            fi
            found=$(find "$service/src" -type f 2>/dev/null | grep -Ev "/($EXCLUDE_DIRS)/")
            if [[ -n "$found" ]]; then
                FILES+="$found "
            else
                echo "  Aucun fichier source trouve dans : $service"
            fi
        else
            echo "  Service non trouve : $service"
        fi
    done

# ============================================================
# Option 3 : Fichiers specifiques par nom (dans un microservice)
# ============================================================
elif [[ "$choice" == "3" ]]; then
    echo "Services disponibles :"
    for i in "${!SERVICES[@]}"; do
        echo "   $((i+1))) ${SERVICES[$i]}"
    done
    echo ""
    echo "Exemple : event-service  (ou 'all' pour chercher dans tous)"
    read -p "Dans quel service chercher : " svc_input
    echo ""

    if [[ "$svc_input" == "all" ]]; then
        SEARCH_DIRS=(".")
    else
        IFS=',' read -ra SEARCH_DIRS <<< "$svc_input"
        # Valider chaque service entre
        VALID_DIRS=()
        for svc in "${SEARCH_DIRS[@]}"; do
            svc=$(echo "$svc" | xargs)
            if [[ -d "$svc" ]]; then
                VALID_DIRS+=("$svc")
                echo "  Service selectionne : $svc"
            else
                echo "  Service non trouve : $svc"
            fi
        done
        SEARCH_DIRS=("${VALID_DIRS[@]}")
        if [[ ${#SEARCH_DIRS[@]} -eq 0 ]]; then
            echo "Aucun service valide. Abandon."
            exit 1
        fi
    fi

    echo ""
    echo "Exemple : UserController.java,application.yml,pom.xml"
    read -p "Entre les noms des fichiers : " input
    echo ""

    IFS=',' read -ra FILE_ARRAY <<< "$input"

    for name in "${FILE_ARRAY[@]}"; do
        name=$(echo "$name" | xargs)
        for search_dir in "${SEARCH_DIRS[@]}"; do
            found=$(find "$search_dir" -type f -name "$name" | grep -Ev "/($EXCLUDE_DIRS)/")
            if [[ -n "$found" ]]; then
                echo "  Trouve : $name  (dans $search_dir)"
                FILES+="$found "
            else
                echo "  Fichier non trouve : $name  (dans $search_dir)"
            fi
        done
    done

# ============================================================
# Option 4 : Dossiers specifiques par nom
# ============================================================
elif [[ "$choice" == "4" ]]; then
    echo "Exemple : controller,service,repository,config"
    read -p "Entre les noms des dossiers : " input
    echo ""

    IFS=',' read -ra FOLDER_ARRAY <<< "$input"

    for folder in "${FOLDER_ARRAY[@]}"; do
        folder=$(echo "$folder" | xargs)
        found_folders=$(find . -type d -iname "$folder" | grep -Ev "/($EXCLUDE_DIRS)/")

        if [[ -n "$found_folders" ]]; then
            echo "  Dossier trouve : $folder"
            while IFS= read -r fd; do
                folder_files=$(find "$fd" -type f | grep -Ev "/($EXCLUDE_DIRS)/")
                FILES+="$folder_files "
            done <<< "$found_folders"
        else
            echo "  Dossier non trouve : $folder"
        fi
    done

else
    echo "Choix invalide"
    exit 1
fi

echo ""

# ============================================================
# Verifier si aucun fichier trouve
# ============================================================
if [[ -z "$(echo $FILES | xargs)" ]]; then
    echo "Aucun fichier a copier. Verifie tes entrees."
    exit 1
fi

# ============================================================
# Ecrire les fichiers dans le fichier de sortie
# ============================================================
count=0
echo "Generation du fichier de sortie..."
echo ""

echo "============================================================" >> "$OUTPUT"
echo "  PROJECT : $PROJECT_NAME" >> "$OUTPUT"
echo "  EXPORT  : $(date +"%Y-%m-%d %H:%M:%S")" >> "$OUTPUT"
echo "============================================================" >> "$OUTPUT"
echo "" >> "$OUTPUT"

for file in $FILES; do
    file=$(echo "$file" | xargs)
    if [[ -f "$file" ]]; then
        echo "===== $file =====" >> "$OUTPUT"
        cat "$file" >> "$OUTPUT"
        echo -e "\n" >> "$OUTPUT"
        ((count++))
    fi
done

# ============================================================
# Resume final
# ============================================================
echo "============================================================"
echo "   Export termine !"
echo "============================================================"
echo "  Fichiers exportes : $count"
echo "  Fichier genere    : $(basename "$OUTPUT")"
echo "============================================================"
echo ""
echo "Chemin complet : $OUTPUT"
echo ""
