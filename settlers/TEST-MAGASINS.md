# Essayer les premiers magasins de Settlers

Dans le profil **Wapiticraft-Settlers-Test**, les blocs sont dans la section Settlers de l’onglet créatif Wapiticraft. Les deux blocs ont aussi une recette de survie. Aucune modification du serveur principal n’est nécessaire.

## Construire deux magasins

1. Pose un **Shop Sign** sur la face verticale d’un mur. Le formulaire s’ouvre à la pose. Entre le nom et choisis la catégorie, par exemple **Groceries** ou **Books**. Le nom et la catégorie enregistrés sont lisibles sur la pancarte. Refais **Maj + clic droit main vide** pour modifier une pancarte.
2. Clique **Define shop zone**. Dans le monde, main vide, fais un clic droit sur le dessus du bloc de plancher du premier coin intérieur, puis un autre sur le coin opposé. Le contour suit ton viseur entre les deux clics. Les deux coins doivent être à la même hauteur, et le sol est limité à 21 × 21 blocs.
3. Clique sur le dessus du bloc de plancher juste derrière la porte, dans le rectangle, avec deux blocs libres au-dessus. L’entrée ressort en bleu. Choisis une hauteur (3 par défaut) et **Confirm zone**. **View outline** permet de regarder le tracé avant la confirmation; un nouveau clic droit au sol revient à l’écran de confirmation. Les zones ne peuvent pas se chevaucher. Recommencer ou annuler conserve la zone précédente jusqu’à une confirmation réussie.
4. Place **Shop shelf** à l’intérieur en laissant de la place pour s’en approcher. Clic droit pour ouvrir son inventaire, comme un coffre, même avec un article en main. Dépose ou reprends le stock par glisser-déposer ou avec Maj + clic. L’étalage a neuf cases, partagées avec les Settlers et Create. La catégorie filtre les dépôts : nourriture réellement mangeable dans l’épicerie; livres dans la librairie. Les catégories livres/décoration/musique utilisent des tags que l’on pourra étendre par paquet de données.

## Brancher Create

- Utilise l’accroupissement pour poser un raccord sur l’étalage plutôt que d’y déposer l’objet tenu.
- **Funnel** sur un côté qui n’est pas la face avant. Inverse son sens avec la clé de Create. Côté sortie, prévois de dégager l’article éjecté, par exemple par un convoyeur; Create ne redépose pas des objets sur un item qui occupe déjà la sortie.
- **Chute** au-dessus pour alimenter, ou sous le bloc pour extraire par gravité vers un coffre. Une Chute sous le bloc peut aussi l’alimenter si un **Encased Fan** fait monter les articles. Le filtre du magasin s’applique aussi par le bas.

## Faire l’essai en jeu

En journée, laisse un Settler entrer et chercher son article. Un habitant affamé cherche de la nourriture; certains vont plutôt d’abord vers leur loisir. Pour voir une conversation, clic droit main vide sur un Settler éveillé **après** une visite. Les premières phrases décrivent ce qu’il a pris ou trouvé, pas le stock actuel à distance. La visite et le dernier article sont sauvegardés. Sans magasin atteignable, il poursuit ses autres activités.

Recherche, dégustation et intérêts sont des comportements de prototype : aucune monnaie, aucune préférence de commerce éditable, une première présentation générique. Le rendu des articles et les interactions dans ton propre village restent de bons points à vérifier en jeu. Les tests en serveur jetable ne modifient pas tes bâtiments.

## Validation automatique et architecture

Depuis la racine : bash scripts/test-settlers.sh test. Un test séparé monte une épicerie et une librairie dans un même chunk avec de vraies portes en bois; il utilise les classes de Create pour les quatre transferts sans mock. Les autres contrôles portent sur les achats, les retours après livraison, les réserves de stock et le rechargement de l’état. Côté serveur, tous les retraits utilisent le même inventaire NeoForge. Le marqueur garde son identifiant et ses coordonnées existantes. L’index des zones confirmées est sauvegardé, même quand la pancarte est hors des chunks chargés. Les visites et les stocks conservent leurs structures précédentes. Aucun code de magasin ne dépend de Musicians.
