#!/usr/bin/env bash
# NuvioTV kaynağına kendi ayarlarımızı uygular. NuvioTV klasörünün içinde çalışır.
set -euo pipefail

degistir() { # dosya, eski, yeni
  grep -qF -- "$2" "$1" || { echo "Bulunamadı: $2 ($1)"; exit 1; }
  sed -i "s|$2|$3|" "$1"
}

# Uygulama adı
degistir app/src/main/res/values/strings.xml '>Nuvio<' '>Darknes TV<'
degistir app/src/debug/res/values/strings.xml '>Nuvio Debug<' '>Darknes TV<'

# Paket adı (resmi Nuvio ile yan yana kurulsun)
degistir app/build.gradle.kts '"com.nuviodebug.com"' '"com.darknesslord19.tv"'

# Resmi güncelleyiciyi kapat (kendi sürümümüzün üzerine yazmaya çalışmasın)
degistir app/build.gradle.kts '"FEATURE_IN_APP_UPDATES_ENABLED", "true"' '"FEATURE_IN_APP_UPDATES_ENABLED", "false"'
