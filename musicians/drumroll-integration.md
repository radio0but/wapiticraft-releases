# Contrat d'événements Drum Roll

Toolkit reste responsable du séquenceur, de l'audio et des événements rythmiques. Il publie maintenant `fr.wapiticraft.tools.api.DrumRollHitEvent` sur `NeoForge.EVENT_BUS` côté serveur pour chaque frappe réellement jouée par un Drum Mat.

L'événement fournit le niveau, la position du Drum Mat, la mesure, le pas, l'index de percussion, la note MIDI et la vélocité. Il n'est émis ni pour une frappe dont le tambour correspondant est absent, ni côté client. Les consommateurs peuvent synchroniser leurs réactions visuelles sur ces notifications ; ils ne doivent pas piloter le séquenceur ni rejouer le son.

Cette interface évite que Toolkit dépende de Musicians. L'étape suivante consiste à associer explicitement un musicien recruté à un poste de batterie et à faire réagir son modèle aux frappes, puis à valider synchronisation et coexistence avec des joueurs en jeu. Cette liaison et l'animation du NPC ne sont pas encore implémentées.
