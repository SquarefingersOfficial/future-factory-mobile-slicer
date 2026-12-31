# Future Factory Mobile Slicer — fork de Pocket Knife

Ce dépôt est un fork, maintenu par **Squarefingers**, de
[Pocket Knife](https://gitlab.com/realoctoapp/pocketknife) (version 1.0.14,
31 décembre 2026), un slicer 3D mobile dont le moteur est
[OrcaSlicer](https://github.com/SoftFever/OrcaSlicer) (`libslic3r` 2.5.5).
Merci à l'auteur d'origine pour ce travail.

## Licence

GNU Affero General Public License v3.0, comme l'original (voir `LICENSE`).
Le nom et le logo Pocket Knife ne sont pas licenciés : ce fork s'appelle
**Future Factory Mobile Slicer**, identifiant d'app
`com.squarefingers.futurefactorymobileslicer`. L'icône d'origine est encore
en place à titre provisoire et doit être remplacée (voir `ICONE-A-CREER.md`).

## Modifications par rapport à l'original (31 décembre 2026)

- Nom Future Factory Mobile Slicer, identifiant d'app
  `com.squarefingers.futurefactorymobileslicer`, schémas d'URL et types de
  documents renommés en conséquence (le schéma `pocketknife://` est conservé
  uniquement pour le retour d'OctoApp, contrat technique, aucun affichage).
- Interface iOS : fond noir profond, jaune Stade Rochelais #FFCC00 en accent
  (bouton principal, sélection), gris très foncé, texte blanc cassé, texte
  noir sur les fonds jaunes ; apparence sombre par défaut.
- Multimatériau/multicouleur débloqués pour tous : l'interrupteur de
  compilation prévu par l'auteur (`PK_PRO_UNLOCKED`) est actif par défaut et
  le garde-fou iOS qui l'ignorait pour les apps de l'App Store est retiré.
  Aucun abonnement, aucun achat.
- Carte « Pro » masquée dans les réglages ; les badges Pro disparaissent
  d'eux-mêmes quand le niveau est débloqué.
- Aucun téléchargement de réglages distants (le fichier de prix
  d'abonnement de l'auteur d'origine n'est plus contacté).
- Aucune clé de rapports de plantage : Sentry reste éteint.
- Entitlements retirés (groupe d'app partagé avec OctoApp, limite mémoire
  augmentée) : incompatibles avec la signature gratuite SideStore utilisée
  pour l'installation privée. À réévaluer si un compte développeur payant
  est pris un jour.
- Liens source/confidentialité pointés vers ce fork (provisoire).
- `profils-u1-mina/` : profils Snapmaker U1 optimisés de Mina (z-hop
  Normal sur les 4 têtes via les profils filament, tour de purge 25 mm,
  couture scarf), en attente d'intégration dans la bibliothèque de profils
  embarquée (pack généré, voir le rapport de préparation du fork).
- `.github/workflows/ios-ipa.yml` : compilation iOS non signée sur Mac
  gratuit GitHub Actions, `.ipa` en artefact, aucun secret. La signature se
  fait chez l'utilisatrice par SideStore avec un identifiant Apple gratuit.

## Auteur des commits

Nom : Squarefingers. Adresse : l'adresse relais GitHub
(`@users.noreply.github.com`), jamais une adresse personnelle.
