# Faim et approvisionnement des Settlers

- Chaque Settler commence à 20 points de nourriture. Il perd un point par 1 200 ticks d’activité (environ 1 minute à 20 TPS), indépendamment de l’heure du monde. Les villages déchargés ne subissent aucune perte rétroactive.
- À 0 nourriture, le Settler perd 1 PV (un demi-cœur) toutes les 10 secondes à 20 TPS. Il peut mourir en Paisible, Facile, Normal ou Difficile. Manger arrête les dégâts de faim.
- L’épicerie fournit la vraie nourriture de l’inventaire des étalages. À basse réserve, les courses alimentaires passent en premier. En urgence, un adulte peut chercher à manger même la nuit et se ravitailler plus souvent. Les enfants reçoivent une part des repas réellement pris par un parent à proximité, sans faire les courses seuls.
- À 8 points ou moins, ils peuvent parler de leur faim dans le chat de proximité et à l’ouverture de leur dialogue. À 0, la plainte devient plus pressante. Les douze tempéraments ont trois variantes par niveau, en français et en anglais. Un délai entre les remarques évite le spam si plusieurs habitants sont près du même joueur.
- Pour l’essai local : ouvre **Wapiticraft-Settlers-Test** et observe un village approvisionné puis un groupe sans accès aux vivres. Pour inspecter un habitant précis en créatif : /data get entity @e[type=wapiticraft_settlers:settler,sort=nearest,limit=1] SettlerHunger.
