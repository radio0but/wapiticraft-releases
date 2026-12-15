# Ce que connaît un Settler

Le modèle ne met pas « ce qu’un habitant est », « ce qu’il veut » et « ce qu’il a vu » dans le même objet.

| Groupe | À conserver | Sert à |
| --- | --- | --- |
| Identité | UUID, prénom, nom de famille, stade de vie, genre, sexe, pronoms et accords; préférences amoureuses des adultes | Rendu, adresses et relations. Aucune déduction du caractère, des goûts ou de l’orientation à partir du skin ou du genre. |
| Tempérament | Sociabilité, curiosité, franchise, patience, sensibilité, expressivité, humour, attrait des habitudes | Poids des formulations et des comportements. Les traits héritables pourront partir d’une moyenne parentale bruitée. |
| État | Faim, repos, confort, social, loisir, humeur et déclencheur | Choisir l’activité et nuancer la réplique sans modifier le tempérament. |
| Intérêts | Poids par catégorie d’articles, par article et par boutique; nouveauté, distance et horaires habituels | Choisir une course, varier entre commerces et donner un sens à l’usage d’articles non alimentaires. |
| Repères | Identifiants du foyer, du lit choisi, des commerces et salles connus; position et date observée | Navigation et réponses locales. Un repère connu ne garantit pas une information actuelle. |
| Relations | Foyer, parents, enfants, partenaire, amis, voisins, familiarité avec les joueurs | Parler de quelqu’un que le Settler connaît et exprimer ce qui le touche. |
| Souvenirs | Identifiant d’événement, type, date, lieu, source/observation, résultat, article ou spectacle, réaction | Parler de faits réellement vécus. |
| Échange | Interlocuteur, intention, embranchement, dernières répliques et durée d’oubli | Varier les réponses et conserver un contexte de courte durée. |

La position exacte, l’heure, l’activité, la zone et la météo viennent du monde au moment de parler. Le stock aperçu est daté. Employer « la dernière fois… » quand c’est une observation passée et actualiser à la prochaine visite.

Résoudre un fait pertinent; choisir l’intention et des phrases compatibles; pondérer par tempérament, relation et état; écarter les variantes utilisées récemment; substituer les noms localisés et conserver le prochain embranchement. Aucun modèle d’IA en jeu.

## Prototype jouable en développement

- **Fiche persistante.** Les habitants qui existaient déjà reçoivent un profil stable dérivé de leur UUID, sans changer d’ancrage, de lit ou de souvenirs. Prénom et nom de famille s’affichent sur l’habitant visé et dans le chat. Un nom donné par une étiquette reste prioritaire.
- **Héritage.** Les yeux, le type de visage, la couleur naturelle des cheveux et la silhouette viennent d’un des parents; le teint peut mélanger les deux. Les six traits de tempérament suivent la moyenne des parents avec une variation de ±14 points, bornée de 0 à 100. Quand le foyer ne choisit pas un parent, le père transmet le nom; s’il y a deux pères ou aucun, le choix par défaut est stable pour toute la fratrie. Les liens sont conservés par UUID. Le calcul et la sauvegarde sont prêts; les naissances et les foyers ne sont pas encore branchés.
- **Look.** Deux silhouettes, huit coiffures, plusieurs teintures et accessoires, douze couleurs et sept familles de tenues. Les intérêts et la personnalité changent les chances, pas les possibilités. Le style est sauvegardé et indépendant du sexe, du genre et de l’orientation. Le client ne reçoit que le nom public et le code d’apparence, puis compose le skin sur place. Aucun service externe.
- **Dialogue.** Un clic droit sur un Settler éveillé ouvre le panneau, main vide ou occupée. En conversation il arrête de marcher et regarde un interlocuteur; il reprend ses activités à la fermeture. Les choix suivent le lieu et le résultat d’une visite (achat, rien trouvé, trajet vers l’étalage bloqué, simple passage). Le tempérament change la formulation. Pas de répétition immédiate par interlocuteur, pas de stock à distance. Les préférences et les achats restent indépendants.

Les naissances naturelles, les relations actives, les tenues qui évoluent en jouant, les embranchements hors des commerces, la réputation et les spectacles restent à brancher. Les tests du domaine couvrent déjà les cas de noms transmis et de ressemblance familiale; la suite de vérification charge aussi des profils dans deux vrais serveurs distincts.

## Premier arbre de dialogue

Le graphe des commerces est dans `data/wapiticraft_settlers/conversations/shops.json` dans les ressources du mod. Il exprime les pages, les libellés et leurs conditions, sans intégrer de faits sur le monde. Les textes sont localisés en FR/EN, avec des salutations reprises de la banque v0.4. On peut enrichir les libellés et les chemins sans changer le sélecteur de répliques; un nouveau type de fait demande un capteur local au jeu.

Le serveur ouvre une session par joueur, valide que l’option appartient encore à la page courante, et libère le Settler au départ du dernier interlocuteur. S’éloigner, se déconnecter ou laisser la conversation inactive la ferme également. Si l’habitant a un lit, il peut prendre congé à l’heure de dormir. Les souvenirs restent sauvegardés, pas les fenêtres en cours.
