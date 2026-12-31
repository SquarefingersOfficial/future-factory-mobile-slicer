# Profils Snapmaker U1 optimisés de Mina

Copies des profils préparés le 31 décembre 2026 (OrcaSlicer 2.5.5, aplanis) :

- `machine.json` — Snapmaker U1 (0.4 nozzle), 4 têtes.
- `process.json` — 0.20 Standard optimisé : couture scarf externe, 3 parois,
  tour de purge 25 mm rectangulaire, prime volume 16.
- `f1.json` à `f4.json` — Snapmaker PLA Basic @U1, une couleur par tête,
  **`filament_z_hop_types = Normal Lift`** (jamais Auto sur la U1) et purge
  minimale sur tour à 10 mm³.

État : en attente d'intégration. La bibliothèque de profils embarquée de
l'app est un pack généré adressé par offsets
(`tools/profiles/dist/library/pack.jsonl` + `presets.json` + manifeste avec
empreintes) ; elle se régénère depuis les profils Orca avec
`tools/profiles/library/build_library.py`, qui exige l'arbre Orca cloné par
`native/setup-orca.sh`. En attendant, ces fichiers peuvent être importés
dans l'app par son mécanisme d'import de profils existant.
