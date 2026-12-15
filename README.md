# lelouchevpn (package com.archivpn.app)

## Mettre en ligne sur GitHub
1. Créez un dépôt, poussez ce dossier.
2. Ajoutez votre image Mario : `app/src/main/res/drawable-nodpi/mario_source.png`
   (le workflow génère `mipmap-*/ic_launcher(_round).png` ; icône de secours si absente).
3. Onglet **Actions** → *Build APK* → téléchargez l'artefact `lelouchevpn-apk`.
   Le workflow clone tout seul `heiher/hev-socks5-tunnel` (moteur natif) dans `app/src/main/jni/`.
   Conseil : épinglez un tag précis de hev-socks5-tunnel pour des builds reproductibles.
4. Release signée (optionnel) : secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Build local
`pip install pillow && python3 tools/gen_icons.py`, clonez hev-socks5-tunnel (récursif) dans
`app/src/main/jni/hev-socks5-tunnel`, puis `gradle assembleDebug` (Gradle 8.7, JDK 17, NDK installé).

## Serveurs / payloads
Onglet **Config** → PIN admin (créé au premier accès) → formulaire. Jetons de payload :
`[crlf] [cr] [lf] [host] [port] [host_port] [method] [split]`.
- SSH Payload : payload envoyé directement au serveur.
- TCP/HTTP : renseignez Proxy HTTP hôte/port, payload type `CONNECT [host_port] HTTP/1.1[crlf]Host: [host][crlf][crlf]`.
- SNI/TLS : champ SNI (SSH encapsulé dans TLS).
- DNS Tunnel / V2Ray : moteurs non intégrés (erreur explicite à la connexion).
Les serveurs d'exemple (`*.example.com`) sont à remplacer.

## Fichiers .archivpn
AES-256-GCM, clé PBKDF2 dérivée de l'AppInstanceID cible (ou clé publique si pas de cible). `locked=true` masque hôte/identifiants dans l'UI.
