<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHParkour

*Parcours avec checkpoints, hologrammes, médailles de temps et protections, et mode infini où les blocs sont envoyés au seul joueur qui saute.*

<img src="https://img.shields.io/badge/Paper-26.4-f2a900?style=for-the-badge" alt="Paper 26.4"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Parcours avec checkpoints, hologrammes, médailles de temps et protections, et mode infini où les blocs sont envoyés au seul joueur qui saute.

Utilisé sur : **Opale**, **Lobby** (mode infini seul, lancé par un objet de la barre).

Objet `toggle-players` : le joueur en parcours voit les autres joueurs en transparence (fantômes, sans armure ni
objet en main), et de nouveau normalement au clic suivant. Chez lui seul, par paquets (`managers/GhostView`) : les autres
joueurs du serveur continuent de le voir, et de voir tout le monde, normalement. L'équipe que la liste des joueurs (SHTab) donne
à chacun est notée au passage et rendue à la fin du parcours ou au clic suivant. Le pseudo flottant reste.

Un clic droit sur une tête posée (`PLAYER_HEAD`, `PLAYER_WALL_HEAD`) ne lance jamais l'action de l'objet tenu (dernier
checkpoint, recommencer, quitter, toggle-players) : le clic est laissé au plugin qui possède la tête, par exemple les
maisons de pain d'épice de SHCollectibles ramassées pendant un parcours.

## Récompenses et sauvegarde

Une commande de récompense (arrivée, checkpoint, médaille) qui échoue est écrite en console avec la commande en cause : les suivantes, les médailles, le retour au point de fin et la remise des objets reçus pendant la course se font quand même. Une récompense de checkpoint est notée comme donnée avant ses commandes, comme une médaille. Chaque arrivée et chaque récompense notée sont écrites dans `playerdata.yml` tout de suite (hors du fil principal), en plus de la sauvegarde toutes les `sauvegarde-minutes` minutes et de celle à la déconnexion. Le fichier d'un parcours (`parkours/<nom>.yml`) est relu dès qu'il change pour les récompenses et les hologrammes ; les points, les plaques et les médailles se relisent avec `/parkour reload`.

Un fichier abîmé n'est jamais écrasé. Celui d'un parcours : ses réglages d'avant restent, `/parkour reload` et `/parkour setup` refusent en le nommant ; au démarrage, ce parcours n'est pas chargé et la console donne la ligne à corriger. `playerdata.yml` et `infini.yml` sont gardés à côté, sous le même nom suivi de `.illisible`.

## Placeholders

| Placeholder | Valeur |
|---|---|
| `%shparkour_<parcours>_duration%` | Meilleur temps du joueur, avec son unité (`19,85 s`, `5 min 12,45 s`), `—` sans temps |
| `%shparkour_<parcours>_time_formatted%` | Meilleur temps du joueur, en secondes (`19.850`), `N/A` sinon |
| `%shparkour_<parcours>_time_ms%` | Meilleur temps du joueur en millisecondes |
| `%shparkour_<parcours>_rank%` | Position du joueur au classement |
| `%shparkour_<parcours>_top_<n>_name%` / `_duration%` / `_time%` / `_ms%` | n-ième du classement |
| `%shparkour_<parcours>_medals%` | Nombre de médailles de temps obtenues par le joueur |
| `%shparkour_<parcours>_medal%` | Sa médaille la plus difficile (nom sans couleur), `N/A` sinon |

Un hologramme FancyHolograms qui affiche ces placeholders doit avoir un `update_text_interval` (par exemple `10s`), sinon son texte n'est jamais recalculé et un temps retiré reste affiché.

## Médailles de temps

Chaque fichier de parcours peut avoir une liste `medailles`. Une médaille a un nom (codes couleur `&` permis), un temps maximal en secondes et des commandes console. Elle se gagne **une seule fois par joueur** : à chaque arrivée, toutes les médailles dont le temps est atteint (temps égal compris) et que le joueur n'a pas encore sont données, commandes exécutées dans l'ordre de la liste. Une arrivée très rapide les gagne donc toutes d'un coup, et une arrivée plus lente ne redonne rien. Les récompenses de première arrivée (`rewards`, `first-time-only`) ne changent pas.

```yaml
medailles:
  - nom: "&6Bronze"
    temps-max: 120          # secondes, décimales permises
    commandes:
      - "eco give {player} 50"
  - nom: "&fArgent"
    temps-max: 90
    commandes:
      - "eco give {player} 100"
```

Variables des commandes : `{player}`, `{parkour_display_name}`, `{medal}` (nom sans couleur), `{time}` (temps formaté) et `{time_ms}`. Le message envoyé au joueur est `medal-earned` de `messages.yml`.

L'**ordre de la liste ne change jamais** : la position d'une médaille l'identifie, et les médailles déjà données sont mémorisées avec les récompenses de checkpoint (index 1000 + position, donc dans `checkpoint-rewards` de `playerdata.yml`). Une médaille de plus s'ajoute à la fin ; les joueurs qui avaient déjà les autres la gagnent à leur prochaine arrivée assez rapide. Une entrée dont `temps-max` n'est pas un nombre supérieur à 0 est ignorée avec un avertissement en console (elle garde sa place dans la liste). `/parkour reload` relit la liste. `/parkour resettime` ne retire pas les médailles déjà données.

## Ligne sous l'arrivée

Sous le message d'arrivée, le joueur lit une seule ligne : « Nouveau record ! 62.310 (1.240 s de mieux) » quand il bat son record, 
« Votre record est 62.310 (à 0.800 s) » sinon, rien à sa première arrivée. Si le parcours a une médaille que le joueur n'a pas encore 
(et que cette arrivée n'atteint pas), la même ligne finit par la plus facile : « Médaille d'Or sous 60 s. ». Sur un parcours sans 
médaille, la première arrivée n'ajoute rien. Les textes sont les clés `arrivee.record-battu`, `arrivee.record-non-battu` et 
`arrivee.prochaine-medaille` de `messages.yml` (variables `{time}`, `{record}`, `{ecart}`, `{medal}`, `{de}`, `{seuil}`). 

## Temps aux checkpoints

Le message d'un checkpoint donne le temps de la course à ce point et l'écart avec le record du joueur au même point, en vert quand il
est en avance, en rouge en retard : « Checkpoint #2 atteint ! 2,77 s (-0,76 s) ». Les temps de passage du record sont gardés dans
`playerdata.yml` (`passages`). Sans record, avec un record d'avant cette mesure ou quand le nombre de checkpoints a changé depuis, le
temps est seul. Textes : `checkpoint-temps.seul`, `.avance` et `.retard` de `messages.yml`.

## Première place perdue

Un joueur qui perd la première place d'un parcours l'apprend tout de suite, ou à sa prochaine connexion (`detrone` de `config.yml` et de
`messages.yml`) : qui est premier maintenant, et de combien. Plusieurs places perdues pendant son absence : seule la dernière est dite.
Rien n'est dit s'il est redevenu premier entre-temps, ou si le temps qui l'avait battu a été retiré.

Un bouton le ramène au parcours si le fichier du parcours a un `retour` : la commande lancée au clic, et la permission qu'il faut au
joueur. Avec la permission d'un warp ouvert seulement pendant une fête, le bouton disparaît avec elle.

```yaml
retour:
  commande: "warp jump"
  permission: "essentials.warps.jump"
```

## Reprise après une déconnexion

Un joueur déconnecté en pleine course, ou coupé par l'arrêt du serveur, peut la reprendre à son dernier checkpoint (`reprise` de
`config.yml`). À son départ rien ne change : inventaire, état et position lui sont rendus, et la course est notée dans `playerdata.yml`
si au moins un checkpoint a été franchi. À son retour, un message lui donne le parcours, le checkpoint et le temps qu'il lui reste, avec
un bouton `[Reprendre]` (`/parkour reprendre`) ; il n'est jamais téléporté d'office.

**Le chrono ne s'arrête pas.** Le départ d'origine est gardé à l'heure du système (il survit à un redémarrage) : l'absence compte dans le
temps, qui vaut donc pour le record et les médailles. La reprise ramène au checkpoint, jamais à l'endroit du départ : partir en pleine
chute ne fait rien gagner.

La course se reprend pendant `reprise.delai-minutes`, sans dépasser le `max-time` du parcours, et une seule fois par coupure. Elle est
perdue si le joueur commence un parcours, si un point du parcours a changé, si le parcours n'est plus là, ou si le joueur n'a plus la
permission `retour.permission` de son fichier (fête finie). Elle est refusée, et reste possible ensuite, depuis un monde de
`reprise.mondes-interdits`, quand une règle de `reprise.refus` s'applique (combat, duel, mini-jeu : un placeholder ou une métadonnée d'un
autre plugin), pendant une partie du mode infini, ou quand un autre plugin garde l'inventaire du joueur. Un parcours quitté par le joueur
et une partie du mode infini ne se reprennent pas. Textes : `reprise.*` de `messages.yml`.

Le serveur doit laisser passer la commande du bouton, et la proposer au client (un client récent demande une confirmation avant de lancer
une commande qu'il ne connaît pas).

## Objets reçus pendant un parcours

L'inventaire du joueur est mis de côté dans `playerstates/` pendant la course. L'expérience gagnée pendant la course reste au joueur. Un objet qui arrive dans l'inventaire de parcours (clé de vote, lot d'un autre plugin, objet ramassé) en est retiré dès qu'il est vu (toutes les 10 ticks), ajouté au fichier d'état et rendu à la fin du parcours, après l'inventaire (fini, quitté, déconnexion, arrêt du serveur). Le joueur est prévenu à l'arrivée et au retour (messages.yml, `objets-recus.*`). Les autres plugins peuvent donc donner leurs récompenses directement. Les objets du parcours portent une marque de données (`shparkour:item`) ; les objets d'interface d'autres plugins listés dans `objets-recus.ignorer` (par défaut la case de pages de SHInventoryPages) restent en place. Une marque de session posée sur le joueur évite de compter deux fois ses objets après un arrêt brutal.

## Mode infini

Des blocs qui apparaissent l'un après l'autre devant le joueur, à l'infini : chaque bloc atteint fait un point, la partie s'arrête quand le joueur tombe. Les blocs sont **envoyés au seul joueur qui saute** par paquets de changement de bloc (`sendBlockChange`) : le serveur garde de l'air à leur place, rien n'est jamais posé dans le monde. Chaque joueur voit trois blocs (celui sous ses pieds, le suivant, un de plus) ; les autres joueurs de la zone ne les voient ni ne les gênent, et jouent les leurs.

**Zones et portails** (`infini.yml`, écrit par `/parkour endless`) : une zone est un volume de monde où les blocs apparaissent, avec un point de retour, une difficulté et un nombre de joueurs maximal. Un portail est une case : y entrer lance une partie dans sa zone (ou dans la moins occupée). `/jumpsecret` lance aussi une partie.

**Les blocs.** Le bloc suivant est à 2 à 5 blocs du précédent sur X ou Z (l'écart vient de la difficulté : `sauts` et `progression` de `config.yml`), au même niveau, un cran plus haut ou plus bas (jamais deux montées de suite, jamais de dénivelé quand l'écart est de 5). Chaque candidat reçoit une note : la colonne du bloc doit être libre dans le monde, la direction où regarde le joueur est tirée au sort un peu plus rarement que les côtés, le demi-tour est le moins probable, et on reste loin des parois de la zone et des blocs des autres joueurs.

`sauts.montee-max` borne l'écart où le bloc suivant peut être plus haut. Un joueur arrêté sur son bloc saute jusqu'à 4,9 blocs au même niveau et 4,1 en montant : avec des écarts de 4 au plus et `montee-max: 3`, tous les sauts se font sans élan (essai `DepartEtPorteeTest`). `blocs-par-difficulte` change la couleur des blocs quand les sauts s'allongent.

**Départ et relance.** `plateforme: 1` fait partir le joueur d'une plateforme de 3 blocs sur 3, le regard tourné vers le premier bloc. `apres-chute: relance` enchaîne les parties : à la chute, le score s'affiche en titre, et une nouvelle partie commence `relance-ticks` plus tard dans la même zone. Le joueur reste dans le mode jusqu'à ce qu'il le quitte (`/jumpsecret quitter`, `/parkour endless stop <joueur>`), qu'il ne bouge plus pendant `inactivite-secondes`, ou qu'il change de serveur. `apres-chute: retour` finit la partie à la première chute.

**Ce que le serveur ne sait pas, la partie le contrôle.** Le serveur ne voit pas ces blocs, donc il laisse un joueur « marcher sur de l'air ». La partie vérifie elle-même :
- un saut compte quand le joueur est sur le bloc visé (à `controle.distance-validation` du centre, à hauteur du dessus) et pas moins de `controle.delai-min-saut-ticks` après le précédent ;
- la chute (sous le bloc actuel) et la sortie par le haut mettent fin à la partie ;
- hors de tout bloc plus de `controle.vol-secondes`, ou `controle.vol-a-plat-deplacements` déplacements d'affilée hors de tout bloc exactement à la même hauteur (un joueur qui saute ou tombe change de hauteur à chaque pas) : vol, la partie s'arrête ; le vol déclaré, les élytres, un passager, une téléportation de plus de `controle.distance-teleportation` blocs ou vers un autre monde aussi ;
- l'inactivité (`inactivite-secondes`) ; les effets de vitesse, de saut, de lévitation et de chute lente sont retirés.

**Les clics ne les effacent pas.** Tout paquet de changement de bloc que le serveur envoie au joueur sur une position de ses blocs (réponse à un clic, bloc posé à côté, autre plugin) est réécrit à l'envoi avec son bloc (`infini/PaquetsInfini`) ; un clic de casse ou de pose fait renvoyer les blocs au tick suivant, et ils sont de toute façon renvoyés toutes les deux secondes. Casse, pose et seau sont refusés pendant la partie.

**Pendant la partie** : pas de dégât de chute, la faim ne descend pas sous 7, le joueur ne lâche rien et ne bouge pas d'objet dans son inventaire. Le droit de voler lui est retiré au départ et les autres plugins de vol et de double saut se mettent en retrait (marque `shparkour.active`, comme dans un parcours) ; ils le redonnent eux-mêmes à la fin. Un portail ne lance rien à un joueur en vol, en élytres ou porté ; une commande le pose sur le premier bloc.

**Scores.** Le meilleur score de chaque joueur, par zone, avec la durée de la partie, est gardé dans `playerdata.yml`, ainsi que le nombre de parties commencées. Chaque partie d'au moins un saut est écrite en console (joueur, score, zone, durée, raison). Le classement trie par score, puis par date du record.

**Barre d'action.** Elle reste affichée pendant toute la partie. À chaque saut, le joueur lit son score et le joueur juste devant lui au classement, avec le score à battre :
« Score 12 • À battre : Pseudo, 45 ». Dépassé, il laisse la place au suivant ; sans personne devant, le joueur lit qu'il est premier. Les
joueurs déjà derrière son record ne sont pas nommés. Textes : `infini.score`, `.score-devant` et `.score-premier` de `messages.yml`.

**Récompenses** (`infini.recompenses` de `config.yml`) : un message, un son et des commandes tous les N sauts (`paliers`), à un score précis (`scores`, `premiere-fois`), quand le score dépasse celui du premier du classement (`record-serveur`), au début et à la fin d'une partie, à l'entrée dans le mode et à la sortie (`entree`, `sortie` : une fois, même si les parties s'enchaînent) ; `moment: fin` joue les commandes à la fin de la partie. Variables `{player}`, `{score}`, `{record}`, `{zone}` ; une commande qui commence par `[p]` est jouée par le joueur.

**Un bouton dans la barre d'un lobby** se fait avec SHJoinItems : l'objet lance `parkour endless start %player% <zone>`, un second, dans un autre kit, lance `parkour endless stop %player%`. Les deux kits s'échangent par les commandes d'`entree` et de `sortie` :

```yaml
    entree:
      commandes:
        - "shjoinitems kit {player} parcours"
    sortie:
      commandes:
        - "shjoinitems kit {player} auto"
```

**Placeholders** (la zone est facultative : sans elle, toutes les zones) :

| Placeholder | Valeur |
|---|---|
| `%shparkour_infini_top_<n>_name%`, `_score%`, `_time%` | n-ième du classement : pseudo, score, durée de sa meilleure partie (`2m 5s`) |
| `%shparkour_infini_<zone>_top_<n>_name%`, `_score%`, `_time%` | le même, dans une zone |
| `%shparkour_infini_best%`, `%shparkour_infini_<zone>_best%` | meilleur score du joueur |
| `%shparkour_infini_rank%`, `%shparkour_infini_<zone>_rank%` | sa place au classement |
| `%shparkour_infini_games%` | parties commencées |
| `%shparkour_infini_score%` | score de la partie en cours (0 hors partie) |
| `%shparkour_infini_playing%`, `%shparkour_infini_<zone>_playing%` | joueurs en partie |

## Protections pendant un parcours

Vol (créatif, spectateur ou donné par un autre plugin), élytres, téléportation, ender pearls, effets (vitesse, saut, lévitation, chute lente) et commandes hors liste blanche sont refusés. Un joueur en mode spectateur ne déclenche pas la plaque de départ. Un joueur qui devient **passager** (monture, véhicule, siège posé sur la tête d'un autre joueur...) quitte le parcours : il serait porté par une entité qui, elle, peut voler ou faire des doubles sauts. Chaque arrivée et chaque `resettime` sont écrits dans la console.

## Dépendances

- Obligatoires : `PlaceholderAPI`, `FancyHolograms`, `packetevents`
- Facultative : `SHInventoryPages` (ses pages sont bloquées pendant un parcours)

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/parkour create <nom>` | `/shpk create <nom>`, `/shparkour create <nom>` | Crée un parcours. Le nom ne prend que des lettres sans accent, des chiffres, `-` et `_`. | `shparkour.admin.create` |
| `/parkour delete <nom>` | `/shpk delete <nom>`, `/shparkour delete <nom>` | Supprime un parcours. | `shparkour.admin.delete` |
| `/parkour setup <nom> <option>` | `/shpk setup <nom> <option>`, `/shparkour setup <nom> <option>` | `setstart`, `setend`, `addcheckpoint`, `editcheckpoint`, `deletecheckpoint`, `setrespawn`, `setendspawn`, `setname`. | `shparkour.admin.setup` |
| `/parkour reload` | `/shpk reload`, `/shparkour reload` | Recharge `config.yml`, `messages.yml`, `infini.yml` et les parcours (médailles comprises). Un fichier qui n'est pas du YAML valide n'est pas appliqué : rien n'est rechargé et le fichier est nommé. | `shparkour.admin.reload` |
| `/parkour resettime <parcours> <pseudo\|uuid>` | `/shpk resettime <parcours> <pseudo\|uuid>`, `/shparkour resettime <parcours> <pseudo\|uuid>`, `/parkour rt <parcours> <pseudo\|uuid>` | Retire le meilleur temps d'un joueur, connecté ou non. Le parcours reste « terminé » : la récompense de première fois n'est pas redonnée. | `shparkour.admin.resettime` |
| `/parkour top <parcours> [page]` | `/shpk top <parcours> [page]`, `/shparkour top <parcours> [page]` | Classement complet avec la date de chaque record. | `shparkour.admin.top` |
| `/parkour endless zone <nom> <create\|pos1\|pos2\|fall\|difficulty <d>\|max <n>\|remove\|info>` | `/shpk endless ...`, `/shparkour endless ...` | Crée et règle une zone du mode infini à la position du staff : `create` la pose, `pos1` et `pos2` règlent ses coins, `fall` le point de retour. | `shparkour.admin.endless.zone` |
| `/parkour endless portal <nom> <add [zone]\|remove>` | `/shpk endless portal ...` | Pose ou retire un portail à la position du staff. | `shparkour.admin.endless.portal` |
| `/parkour endless start <joueur> [zone]` | `/shpk endless start ...` | Lance une partie à un joueur. | `shparkour.admin.endless.start` |
| `/parkour endless stop <joueur>` | `/shpk endless stop ...` | Arrête la partie d'un joueur. | `shparkour.admin.endless.stop` |
| `/parkour endless reset <joueur> [zone]` | `/shpk endless reset ...` | Retire le score d'un joueur (une zone, ou toutes). | `shparkour.admin.endless.reset` |
| `/parkour endless top [zone] [page]`, `/parkour endless list` | `/shpk endless ...` | Classement complet par pages ; parties en cours, leurs blocs, zones et portails. | `shparkour.admin.endless.top` |
| `/parkour reprendre` | `/shpk reprendre`, `/shparkour reprendre` | Reprend, à son dernier checkpoint, sa course coupée par une déconnexion. | |
| `/jumpsecret [start\|quitter\|top [zone]\|liste]` | | Lance (sans argument) ou arrête sa partie du mode infini, classement, joueurs en partie. | `shparkour.endless` |

Le pseudo de `resettime` est cherché dans les données du plugin (pas de requête Mojang : le proxy est en online-mode et rendrait l'UUID premium au lieu de l'UUID du serveur).

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shparkour.admin.*` | Donne un accès complet à toutes les commandes d'administration de SHParkour. | `op` |
| `shparkour.admin.create` | Permet de créer un nouveau parcours avec /parkour create. | `op` |
| `shparkour.admin.delete` | Permet de supprimer un parcours existant avec /parkour delete. | `op` |
| `shparkour.admin.setup` | Permet de configurer les points d'un parcours avec /parkour setup. | `op` |
| `shparkour.admin.reload` | Permet de recharger la configuration du plugin avec /parkour reload. | `op` |
| `shparkour.admin.bypass.commands` | Permet à un administrateur d'utiliser des commandes normalement bloquées pendant un parkour. | `op` |
| `shparkour.admin.resettime` | Permet de retirer le temps d'un joueur d'un parcours (classements compris). | `op` |
| `shparkour.admin.top` | Permet de consulter le classement complet d'un parcours avec /parkour top. | `op` |
| `shparkour.admin.endless` | Toutes les sous-commandes de /parkour endless (zones, portails, parties, scores du mode infini). | `op` |
| `shparkour.admin.endless.zone`, `.portal`, `.start`, `.stop`, `.reset`, `.top` | Une sous-commande de /parkour endless chacune (`list` demande `.top`). | `op` |
| `shparkour.endless` | Permet d'utiliser /jumpsecret (mode infini). Les portails ne demandent aucune permission. | `true` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHParkour/
├── <a href="src/main/resources/config.yml">config.yml</a>
├── <a href="src/main/resources/messages.yml">messages.yml</a>
├── <a href="src/main/resources/infini.yml">infini.yml</a> <i>(zones et portails du mode infini)</i>
├── parkours/<i>&lt;nom&gt;.yml</i> <i>(modèle : <a href="src/main/resources/parkour_template.yml">parkour_template.yml</a>)</i>
└── playerdata.yml
</pre>

`playerdata.yml` (écrit par le plugin, sauvegardé toutes les 5 minutes, aux déconnexions et à l'arrêt) :

```yaml
players:
  <uuid>:
    name: Pseudo            # dernier pseudo connu
    best-times:
      usine: 19850          # meilleur temps en ms
    record-dates:
      usine: 1761955200000  # date du record (epoch ms)
    passages:
      usine: [6420, 13980]  # temps à chaque checkpoint de la course du record, en ms
    detrone:                # première place perdue pendant son absence, pas encore dite
      parcours: usine
      nom: Usine
    reprise:                # course coupée, à reprendre avant « limite »
      parcours: usine
      nom: Usine
      points: 4fe7674       # résumé des points du parcours : s'il change, la course ne se reprend plus
      passages: [6420]      # temps à chaque checkpoint franchi, en ms
      depart: 1766600000000 # départ de la course (epoch ms)
      limite: 1766600600000
    completed: [usine]      # parcours déjà terminés : récompense de première fois acquise
    checkpoint-rewards:
      easter: [0, 1]        # récompenses de checkpoint déjà données
      usine: [1000, 1001]   # médailles de temps déjà données (1000 + position dans la liste medailles)
    infini:
      secret: {score: 63, secondes: 119, date: 1765000000000}   # meilleur score du mode infini, par zone
    parties: 26             # parties du mode infini commencées
```

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le pom parent et les classes communes viennent de [SHSocle](https://github.com/CryLegende/SHSocle) : `mvn install` dans son dossier avant la première compilation.

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
