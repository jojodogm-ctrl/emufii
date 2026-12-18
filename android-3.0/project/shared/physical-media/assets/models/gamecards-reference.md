# DS and 3DS game cards

`3ds-card.glb` is Emufii's reconstruction of a white CTR-005 shell.
[Front and rear photographs](https://www.gameverifying.com/wiki/cart-based-systems/3ds)
guided the arrangement of the lug, label recess, rear ribs and 17 contacts.
The dimensions follow [cartridge measurements](https://consolemods.org/wiki/Dimensions_for_Game_Cartridges).

Follow the [Node.js setup](README.md) and run `node tools/make-gamecards.mjs`
from `shared/physical-media`. The labelled face points along +Z and the insertion edge
toward −Y. Apply the artwork to the existing `media_label` material to
preserve the clipped corners. The mesh and generator are under the
[project licence](../../../../LICENSE).

The DS card in the app uses a different source. See the [DS card
attribution and instructions](ds-card-source.md) for its author, terms
and conversion steps.
