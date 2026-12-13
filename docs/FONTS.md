# Fonts (TXT-02, TXT-15)

VEDIT Studio ships the owner's 150 fonts (list of 2026-12-13), in ten groups of fifteen, in the owner's order. Every file is taken unmodified from the Google Fonts repository (`github.com/google/fonts`, `ofl/` and `apache/` folders) at build time of this change; the app never downloads anything. Each font's licence file sits next to it in `engine/render/src/main/assets/fonts/` (`OFL-<id>.txt` or `Apache-<id>.txt`) and is shown in **Settings › About › Open-source licences**.

- **Licences:** 145 fonts are under the SIL Open Font License 1.1, five (Satisfy, Yellowtail, Permanent Marker, Special Elite, Roboto Slab) under the Apache License 2.0. Both allow bundling in an app. The files are not modified (no subsetting), so no Reserved Font Name question arises.
- **Impact, Arial and Helvetica** are proprietary and can't be shipped. Open look-alikes stand in for them and say so in their names: **Antonio (Impact style)**, **Arimo (Arial style)** (metric-compatible with Arial), **Hanken Grotesk (Helvetica style)**. The owner can import licensed copies of the originals through **My Fonts**.
- **Size:** the font files add 48.3 MB uncompressed (48,333,480 B) plus 0.7 MB of licence texts. The largest are Merriweather (4.6 MB, a variable font with three axes), Rampart One (3.7 MB, Japanese glyphs) and Noto Sans (2.0 MB, many scripts).
- **Faces:** only the upright faces ship. Variable fonts (`-Variable.ttf`) give every weight in their range through the `wght` axis; static families ship Regular and, where one exists, Bold. Italic is drawn by slanting (as before), not from separate italic files, which would roughly double the size.
- **Ids:** projects store a font by its id. The six fonts of earlier versions keep their ids (`lato`, `anton`, `bebas`, `abril`, `pacifico`, `spacemono`) and their exact files, so old projects look the same.

## How weights are drawn

`FontFace.of` (`:core:model`) picks the face for a style's weight (100 to 1000) and Bold (adds 300, at least 700): a variable font gets that `wght` value clamped to its range; a static font uses its Bold file from 600 up, or a drawn (synthetic) bold if it has none. Imported fonts are drawn as they are, with a drawn bold from 600 up. The one `TextRenderer` does this for the preview, animated text and the export alike.

## Memory

Nothing is loaded until a font is used. `FontRegistry` reads a font file once into a direct buffer (LRU, 24 MB), builds each weight over that same buffer, and keeps 48 typefaces in an LRU; the Fonts tab is a lazy grid and loads each tile's font off the main thread. On memory pressure (`onTrimMemory`, running low or worse) the caches are emptied and fonts load again when next drawn.

## Updating the list

`tools/fonts/` holds the owner's list (`names.txt`) and the three scripts used: `resolve.py` finds each family's folder and metadata in google/fonts, `fetch.py` downloads the upright files and licence of each, and `gen.py` copies them into the assets (renaming `Family[axes].ttf` to `Family-Variable.ttf`) and writes `core/model/.../text/BundledFontList.kt`. Run them with `python3 -I`, check the tables below, and never change an existing id.

## The 150 fonts

### Modern Clean

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 1 | Montserrat | `montserrat` | Montserrat-Variable.ttf | 100–900 | OFL 1.1 | 744,936 B | 0f7b311b2f3279e4 |
| 2 | Poppins | `poppins` | Poppins-Regular.ttf, Poppins-Bold.ttf | Regular, Bold | OFL 1.1 | 160,316 / 155,996 B | 7e65201e9b79159e / 983676516167748b |
| 3 | Inter | `inter` | Inter-Variable.ttf | 100–900 | OFL 1.1 | 876,576 B | 29160a80ff49ddca |
| 4 | Roboto | `roboto` | Roboto-Variable.ttf | 100–900 | OFL 1.1 | 488,584 B | d7598e12c5dbef09 |
| 5 | Open Sans | `opensans` | OpenSans-Variable.ttf | 300–800 | OFL 1.1 | 532,636 B | 36643644f318a812 |
| 6 | Lato | `lato` | Lato-Regular.ttf, Lato-Bold.ttf | Regular, Bold | OFL 1.1 | 656,568 / 656,544 B | d636e4683231f931 / 8a0aace75d33794e |
| 7 | Nunito | `nunito` | Nunito-Variable.ttf | 200–1000 | OFL 1.1 | 276,932 B | bb55a5ca5c204233 |
| 8 | Raleway | `raleway` | Raleway-Variable.ttf | 100–900 | OFL 1.1 | 312,352 B | 8bbcc3eb8275c388 |
| 9 | Work Sans | `worksans` | WorkSans-Variable.ttf | 100–900 | OFL 1.1 | 361,072 B | f50f61f2ba738e23 |
| 10 | Manrope | `manrope` | Manrope-Variable.ttf | 200–800 | OFL 1.1 | 164,700 B | 3ae11c49db0455a3 |
| 11 | DM Sans | `dmsans` | DMSans-Variable.ttf | 100–1000 | OFL 1.1 | 240,164 B | 8cd08d97e89c24d0 |
| 12 | Outfit | `outfit` | Outfit-Variable.ttf | 100–900 | OFL 1.1 | 110,884 B | fc7287273e669297 |
| 13 | Plus Jakarta Sans | `plusjakartasans` | PlusJakartaSans-Variable.ttf | 200–800 | OFL 1.1 | 176,288 B | 89b3fb38aa0d275d |
| 14 | Urbanist | `urbanist` | Urbanist-Variable.ttf | 100–900 | OFL 1.1 | 84,840 B | 748362d51eb27684 |
| 15 | Rubik | `rubik` | Rubik-Variable.ttf | 300–900 | OFL 1.1 | 359,804 B | 1b3a7437ba2af80e |

### Bold Strong

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 16 | Anton | `anton` | Anton-Regular.ttf | one | OFL 1.1 | 170,812 B | a4ba3a92350ebb03 |
| 17 | Bebas Neue | `bebas` | BebasNeue-Regular.ttf | one | OFL 1.1 | 61,400 B | 08e4623805102d81 |
| 18 | Oswald | `oswald` | Oswald-Variable.ttf | 200–700 | OFL 1.1 | 172,088 B | 5b38c246e255a12f |
| 19 | Archivo Black | `archivoblack` | ArchivoBlack-Regular.ttf | one | OFL 1.1 | 90,988 B | dd9a89a019b4849f |
| 20 | Barlow Condensed | `barlowcondensed` | BarlowCondensed-Regular.ttf, BarlowCondensed-Bold.ttf | Regular, Bold | OFL 1.1 | 102,480 / 109,912 B | 583cec5da3b84bc4 / e476562ec9c1e16c |
| 21 | League Spartan | `leaguespartan` | LeagueSpartan-Variable.ttf | 100–900 | OFL 1.1 | 95,116 B | 2dbb6290b39ab7c4 |
| 22 | Teko | `teko` | Teko-Variable.ttf | 300–700 | OFL 1.1 | 292,108 B | d1321889f262bbbf |
| 23 | Antonio (Impact style) | `antonio` | Antonio-Variable.ttf | 100–700 | OFL 1.1 | 74,104 B | 9e95a2258ecdf3e4 |
| 24 | Black Ops One | `blackopsone` | BlackOpsOne-Regular.ttf | one | OFL 1.1 | 166,532 B | 282a825b5f294377 |
| 25 | Staatliches | `staatliches` | Staatliches-Regular.ttf | one | OFL 1.1 | 63,316 B | 8395212aa4c6c353 |
| 26 | Alfa Slab One | `alfaslabone` | AlfaSlabOne-Regular.ttf | one | OFL 1.1 | 97,376 B | 28664afa698a3393 |
| 27 | Bungee | `bungee` | Bungee-Regular.ttf | one | OFL 1.1 | 118,996 B | c4f5361ce120af3e |
| 28 | Russo One | `russoone` | RussoOne-Regular.ttf | one | OFL 1.1 | 39,124 B | bc0abcc660bd8b7a |
| 29 | Saira Condensed | `sairacondensed` | SairaCondensed-Regular.ttf, SairaCondensed-Bold.ttf | Regular, Bold | OFL 1.1 | 95,068 / 96,428 B | 8f26edd9f2277948 / 560297e4bccfb8c6 |
| 30 | Big Shoulders Display | `bigshouldersdisplay` | BigShouldersDisplay-Variable.ttf | 100–900 | OFL 1.1 | 219,532 B | 60e208dc276a1c35 |

### Cinematic Elegant

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 31 | Cinzel | `cinzel` | Cinzel-Variable.ttf | 400–900 | OFL 1.1 | 125,468 B | f4d83d34d1f6c741 |
| 32 | Playfair Display | `playfairdisplay` | PlayfairDisplay-Variable.ttf | 400–900 | OFL 1.1 | 300,724 B | c40f2293766a503b |
| 33 | Cormorant Garamond | `cormorantgaramond` | CormorantGaramond-Variable.ttf | 300–700 | OFL 1.1 | 1,195,560 B | b20b7d9626dd956b |
| 34 | Bodoni Moda | `bodonimoda` | BodoniModa-Variable.ttf | 400–900 | OFL 1.1 | 162,104 B | 550f5e34ee0a828d |
| 35 | Libre Baskerville | `librebaskerville` | LibreBaskerville-Variable.ttf | 400–700 | OFL 1.1 | 171,900 B | 05a95421961341c5 |
| 36 | DM Serif Display | `dmserifdisplay` | DMSerifDisplay-Regular.ttf | one | OFL 1.1 | 76,580 B | 8cc3643535edf039 |
| 37 | Prata | `prata` | Prata-Regular.ttf | one | OFL 1.1 | 101,284 B | 3b2b880737be3bda |
| 38 | Marcellus | `marcellus` | Marcellus-Regular.ttf | one | OFL 1.1 | 46,004 B | 1cf0cd10b17d35e8 |
| 39 | Forum | `forum` | Forum-Regular.ttf | one | OFL 1.1 | 303,316 B | 5c9fbe9c4ce76d02 |
| 40 | Abril Fatface | `abril` | AbrilFatface-Regular.ttf | one | OFL 1.1 | 67,364 B | 5971d4a3758a922a |
| 41 | GFS Didot | `gfsdidot` | GFSDidot-Regular.ttf | one | OFL 1.1 | 191,168 B | 4fc784ab824e8866 |
| 42 | Lora | `lora` | Lora-Variable.ttf | 400–700 | OFL 1.1 | 212,196 B | 822a6621ccbe8d97 |
| 43 | Spectral | `spectral` | Spectral-Regular.ttf, Spectral-Bold.ttf | Regular, Bold | OFL 1.1 | 261,088 / 273,220 B | c89021dc20720c8d / 70ddb1ec6ae3b0b8 |
| 44 | Cardo | `cardo` | Cardo-Regular.ttf, Cardo-Bold.ttf | Regular, Bold | OFL 1.1 | 400,468 / 348,320 B | bcb81f376f1c3892 / 6c9383b1471936ee |
| 45 | Old Standard TT | `oldstandardtt` | OldStandard-Regular.ttf, OldStandard-Bold.ttf | Regular, Bold | OFL 1.1 | 249,668 / 267,128 B | 42717a1280b523a5 / 7d831e9d799ad23e |

### Aesthetic Minimalist

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 46 | Josefin Sans | `josefinsans` | JosefinSans-Variable.ttf | 100–700 | OFL 1.1 | 118,588 B | 9255abdb5f393bc5 |
| 47 | Quicksand | `quicksand` | Quicksand-Variable.ttf | 300–700 | OFL 1.1 | 124,824 B | 39c9b64223561f56 |
| 48 | Comfortaa | `comfortaa` | Comfortaa-Variable.ttf | 300–700 | OFL 1.1 | 201,756 B | 0fc3f45dc48b614d |
| 49 | Jost | `jost` | Jost-Variable.ttf | 100–900 | OFL 1.1 | 134,996 B | 6343b70971000b04 |
| 50 | Tenor Sans | `tenorsans` | TenorSans-Regular.ttf | one | OFL 1.1 | 131,896 B | 350c882fa9f19927 |
| 51 | Questrial | `questrial` | Questrial-Regular.ttf | one | OFL 1.1 | 184,176 B | 0ee7f2debabb1377 |
| 52 | Mulish | `mulish` | Mulish-Variable.ttf | 200–1000 | OFL 1.1 | 211,988 B | 00f1105796291a2f |
| 53 | Assistant | `assistant` | Assistant-Variable.ttf | 200–800 | OFL 1.1 | 99,496 B | 1c3b393884f8fb13 |
| 54 | Albert Sans | `albertsans` | AlbertSans-Variable.ttf | 100–900 | OFL 1.1 | 129,000 B | 8fe5d4cf5822d709 |
| 55 | Lexend | `lexend` | Lexend-Variable.ttf | 100–900 | OFL 1.1 | 175,756 B | 3add53e641fbc81d |
| 56 | Figtree | `figtree` | Figtree-Variable.ttf | 300–900 | OFL 1.1 | 62,712 B | 26ad3db9b31ff7dd |
| 57 | Epilogue | `epilogue` | Epilogue-Variable.ttf | 100–900 | OFL 1.1 | 202,996 B | 012f651b45f47c10 |
| 58 | Sora | `sora` | Sora-Variable.ttf | 100–800 | OFL 1.1 | 111,400 B | 84ff7096ae3ec6c8 |
| 59 | Exo 2 | `exo2` | Exo2-Variable.ttf | 100–900 | OFL 1.1 | 303,940 B | 205a448676a2586f |
| 60 | Cabin | `cabin` | Cabin-Variable.ttf | 400–700 | OFL 1.1 | 165,468 B | a16576e6cec01cf9 |

### Handwritten Signature

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 61 | Dancing Script | `dancingscript` | DancingScript-Variable.ttf | 400–700 | OFL 1.1 | 133,636 B | 21808625578fe8d8 |
| 62 | Pacifico | `pacifico` | Pacifico-Regular.ttf | one | OFL 1.1 | 329,380 B | 5b6c0d5334a7bf77 |
| 63 | Great Vibes | `greatvibes` | GreatVibes-Regular.ttf | one | OFL 1.1 | 457,588 B | 8d509802186f1b51 |
| 64 | Allura | `allura` | Allura-Regular.ttf | one | OFL 1.1 | 246,632 B | 9c142b2e515832c0 |
| 65 | Sacramento | `sacramento` | Sacramento-Regular.ttf | one | OFL 1.1 | 79,696 B | 9341fda10adbfeb7 |
| 66 | Caveat | `caveat` | Caveat-Variable.ttf | 400–700 | OFL 1.1 | 403,648 B | 0bdb6b660482d315 |
| 67 | Kaushan Script | `kaushanscript` | KaushanScript-Regular.ttf | one | OFL 1.1 | 210,672 B | 6d8d379d9bba9817 |
| 68 | Satisfy | `satisfy` | Satisfy-Regular.ttf | one | Apache 2.0 | 47,928 B | 55bb141a0a23a322 |
| 69 | Yellowtail | `yellowtail` | Yellowtail-Regular.ttf | one | Apache 2.0 | 62,216 B | 3e06841b13000975 |
| 70 | Cookie | `cookie` | Cookie-Regular.ttf | one | OFL 1.1 | 43,800 B | 9daf3cc9e5efe1b6 |
| 71 | Lobster | `lobster` | Lobster-Regular.ttf | one | OFL 1.1 | 406,076 B | d6568e697fd50ced |
| 72 | Permanent Marker | `permanentmarker` | PermanentMarker-Regular.ttf | one | Apache 2.0 | 74,632 B | 28f82c8a7943cb8e |
| 73 | Kalam | `kalam` | Kalam-Regular.ttf, Kalam-Bold.ttf | Regular, Bold | OFL 1.1 | 427,360 / 460,896 B | 57cecb63d4608019 / 2f6576601db015d4 |
| 74 | Patrick Hand | `patrickhand` | PatrickHand-Regular.ttf | one | OFL 1.1 | 214,772 B | 0f173b3e6cb6d1af |
| 75 | Indie Flower | `indieflower` | IndieFlower-Regular.ttf | one | OFL 1.1 | 108,196 B | ccc94b22b156e9c5 |

### Gaming Futuristic

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 76 | Orbitron | `orbitron` | Orbitron-Variable.ttf | 400–900 | OFL 1.1 | 38,576 B | f42db2dd16e64225 |
| 77 | Audiowide | `audiowide` | Audiowide-Regular.ttf | one | OFL 1.1 | 69,916 B | c7c0f2b0f6fad8c6 |
| 78 | Michroma | `michroma` | Michroma-Regular.ttf | one | OFL 1.1 | 64,344 B | b62301163788bc5b |
| 79 | Rajdhani | `rajdhani` | Rajdhani-Regular.ttf, Rajdhani-Bold.ttf | Regular, Bold | OFL 1.1 | 377,860 / 400,680 B | 6e1fc228a8318251 / 691470dd3286a14e |
| 80 | Chakra Petch | `chakrapetch` | ChakraPetch-Regular.ttf, ChakraPetch-Bold.ttf | Regular, Bold | OFL 1.1 | 78,488 / 78,384 B | 98fcd638baa5c81f / 65fbf76d95651697 |
| 81 | Oxanium | `oxanium` | Oxanium-Variable.ttf | 200–800 | OFL 1.1 | 43,536 B | 2ce01d946e1e1ffc |
| 82 | Share Tech Mono | `sharetechmono` | ShareTechMono-Regular.ttf | one | OFL 1.1 | 43,272 B | 9ceab1f87414829a |
| 83 | Space Grotesk | `spacegrotesk` | SpaceGrotesk-Variable.ttf | 300–700 | OFL 1.1 | 136,676 B | acad6de1fc93436f |
| 84 | Space Mono | `spacemono` | SpaceMono-Regular.ttf, SpaceMono-Bold.ttf | Regular, Bold | OFL 1.1 | 99,356 / 98,232 B | 95837e182baeeada / 405e73d41afb7e59 |
| 85 | Quantico | `quantico` | Quantico-Regular.ttf, Quantico-Bold.ttf | Regular, Bold | OFL 1.1 | 20,940 / 20,896 B | 7f27dfb0658914ac / e3a88a18c85bfa8c |
| 86 | Electrolize | `electrolize` | Electrolize-Regular.ttf | one | OFL 1.1 | 55,712 B | aa81ab9015fc0190 |
| 87 | Aldrich | `aldrich` | Aldrich-Regular.ttf | one | OFL 1.1 | 56,548 B | bcabd8e6db3e8cb5 |
| 88 | Titillium Web | `titilliumweb` | TitilliumWeb-Regular.ttf, TitilliumWeb-Bold.ttf | Regular, Bold | OFL 1.1 | 63,660 / 59,884 B | 7b6b4452c65cc8b8 / e2e8e1812041e2c5 |
| 89 | Bruno Ace | `brunoace` | BrunoAce-Regular.ttf | one | OFL 1.1 | 56,748 B | 2ebb34cae30afcb6 |
| 90 | Exo | `exo` | Exo-Variable.ttf | 100–900 | OFL 1.1 | 175,092 B | 2f08f818f1135ac5 |

### Retro Vintage

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 91 | Righteous | `righteous` | Righteous-Regular.ttf | one | OFL 1.1 | 43,104 B | 2ffb3fe5c27d7e65 |
| 92 | Fredoka | `fredoka` | Fredoka-Variable.ttf | 300–700 | OFL 1.1 | 159,184 B | 2ba02e68b152868a |
| 93 | Lilita One | `lilitaone` | LilitaOne-Regular.ttf | one | OFL 1.1 | 28,092 B | f5b641c45c69d772 |
| 94 | Bowlby One SC | `bowlbyonesc` | BowlbyOneSC-Regular.ttf | one | OFL 1.1 | 55,200 B | dc9f2325fb6bab32 |
| 95 | Bungee Shade | `bungeeshade` | BungeeShade-Regular.ttf | one | OFL 1.1 | 304,936 B | 665c626082682b46 |
| 96 | Monoton | `monoton` | Monoton-Regular.ttf | one | OFL 1.1 | 51,604 B | 951c4cea65ffede7 |
| 97 | Special Elite | `specialelite` | SpecialElite-Regular.ttf | one | Apache 2.0 | 166,180 B | a776fcb4ceb8bdf0 |
| 98 | Rye | `rye` | Rye-Regular.ttf | one | OFL 1.1 | 183,244 B | b7edee5e615ae1b6 |
| 99 | Graduate | `graduate` | Graduate-Regular.ttf | one | OFL 1.1 | 59,296 B | 971222b309851d86 |
| 100 | Unica One | `unicaone` | UnicaOne-Regular.ttf | one | OFL 1.1 | 71,872 B | 5d5861ae199cb690 |
| 101 | Changa One | `changaone` | ChangaOne-Regular.ttf | one | OFL 1.1 | 22,736 B | 7ac4d26a3a45b473 |
| 102 | Passion One | `passionone` | PassionOne-Regular.ttf, PassionOne-Bold.ttf | Regular, Bold | OFL 1.1 | 24,940 / 24,716 B | 86fea5001e5d751c / 3a7249909b2e56e8 |
| 103 | Fascinate | `fascinate` | Fascinate-Regular.ttf | one | OFL 1.1 | 51,900 B | 2f3d4e1d3b1f58ba |
| 104 | Grenze Gotisch | `grenzegotisch` | GrenzeGotisch-Variable.ttf | 100–900 | OFL 1.1 | 193,492 B | 701b299d8dc002a2 |
| 105 | Barlow | `barlow` | Barlow-Regular.ttf, Barlow-Bold.ttf | Regular, Bold | OFL 1.1 | 104,068 / 108,220 B | 95aa02c7c43096e0 / 84e6a4d61e7c3e21 |

### Subtitle Readability

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 106 | Noto Sans | `notosans` | NotoSans-Variable.ttf | 100–900 | OFL 1.1 | 2,049,096 B | bfb7bb691513f12e |
| 107 | Noto Sans Display | `notosansdisplay` | NotoSansDisplay-Variable.ttf | 100–900 | OFL 1.1 | 1,544,512 B | deaa68141fa5ad21 |
| 108 | Roboto Condensed | `robotocondensed` | RobotoCondensed-Variable.ttf | 100–900 | OFL 1.1 | 371,616 B | dace262afcee68a5 |
| 109 | Arimo (Arial style) | `arimo` | Arimo-Variable.ttf | 400–700 | OFL 1.1 | 496,268 B | e43898b143ec826a |
| 110 | Hanken Grotesk (Helvetica style) | `hankengrotesk` | HankenGrotesk-Variable.ttf | 100–900 | OFL 1.1 | 132,892 B | 813b3f8fa0965405 |
| 111 | Source Sans 3 | `sourcesans3` | SourceSans3-Variable.ttf | 200–900 | OFL 1.1 | 646,340 B | 042fe2cc0b933e32 |
| 112 | IBM Plex Sans | `ibmplexsans` | IBMPlexSans-Variable.ttf | 100–700 | OFL 1.1 | 537,244 B | 3b031aa421617420 |
| 113 | IBM Plex Mono | `ibmplexmono` | IBMPlexMono-Regular.ttf, IBMPlexMono-Bold.ttf | Regular, Bold | OFL 1.1 | 135,580 / 137,784 B | 6a3412f058c7d8df / ac27abd6450a64dd |
| 114 | Atkinson Hyperlegible | `atkinsonhyperlegible` | AtkinsonHyperlegible-Regular.ttf, AtkinsonHyperlegible-Bold.ttf | Regular, Bold | OFL 1.1 | 54,348 / 55,256 B | 7fb917c89019896d / 5a3b0c8cc8ca5451 |
| 115 | PT Sans | `ptsans` | PT_Sans-Web-Regular.ttf, PT_Sans-Web-Bold.ttf | Regular, Bold | OFL 1.1 | 442,960 / 470,240 B | 9cc831490532009b / 3128bd5ecf01816e |
| 116 | Fira Sans | `firasans` | FiraSans-Regular.ttf, FiraSans-Bold.ttf | Regular, Bold | OFL 1.1 | 456,996 / 489,720 B | c29556a2719bf613 / a4d8e149ecdd4874 |
| 117 | Public Sans | `publicsans` | PublicSans-Variable.ttf | 100–900 | OFL 1.1 | 103,316 B | d75a7dc1a27eb9e3 |
| 118 | Hind | `hind` | Hind-Regular.ttf, Hind-Bold.ttf | Regular, Bold | OFL 1.1 | 299,532 / 286,604 B | 01de158022f53077 / 330c54396bc27628 |
| 119 | Karla | `karla` | Karla-Variable.ttf | 200–800 | OFL 1.1 | 94,016 B | ed3ca4cd9bdd899c |
| 120 | Archivo | `archivo` | Archivo-Variable.ttf | 100–900 | OFL 1.1 | 658,596 B | 0e094a7d3c7c4c25 |

### Serif Editorial

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 121 | Merriweather | `merriweather` | Merriweather-Variable.ttf | 300–900 | OFL 1.1 | 4,628,080 B | d0ed0e359e396af7 |
| 122 | Bitter | `bitter` | Bitter-Variable.ttf | 100–900 | OFL 1.1 | 328,636 B | ef2b9a711fb02f1e |
| 123 | Crimson Text | `crimsontext` | CrimsonText-Regular.ttf, CrimsonText-Bold.ttf | Regular, Bold | OFL 1.1 | 107,200 / 112,796 B | 48e6c5d5ad1d0159 / a3a0765fc5e8d0b4 |
| 124 | Newsreader | `newsreader` | Newsreader-Variable.ttf | 200–800 | OFL 1.1 | 451,664 B | 8a08d13f8a6c0d51 |
| 125 | Fraunces | `fraunces` | Fraunces-Variable.ttf | 100–900 | OFL 1.1 | 360,440 B | 177ff6c0f14e5550 |
| 126 | EB Garamond | `ebgaramond` | EBGaramond-Variable.ttf | 400–800 | OFL 1.1 | 851,176 B | ef9512f92f6d579e |
| 127 | Alegreya | `alegreya` | Alegreya-Variable.ttf | 400–900 | OFL 1.1 | 425,288 B | ba5564634b93a8f8 |
| 128 | Vollkorn | `vollkorn` | Vollkorn-Variable.ttf | 400–900 | OFL 1.1 | 577,864 B | 4ebef434f76f8028 |
| 129 | Zilla Slab | `zillaslab` | ZillaSlab-Regular.ttf, ZillaSlab-Bold.ttf | Regular, Bold | OFL 1.1 | 270,104 / 273,044 B | 41a4626844da9216 / 4ec3a04a4eef3707 |
| 130 | Arvo | `arvo` | Arvo-Regular.ttf, Arvo-Bold.ttf | Regular, Bold | OFL 1.1 | 38,780 / 37,652 B | f41bd41471ec2db7 / 6239b2edee762db0 |
| 131 | Roboto Slab | `robotoslab` | RobotoSlab-Variable.ttf | 100–900 | Apache 2.0 | 251,880 B | 786ae192477447d3 |
| 132 | Slabo 27px | `slabo27px` | Slabo27px-Regular.ttf | one | OFL 1.1 | 56,088 B | 7615a9e35725401d |
| 133 | Inknut Antiqua | `inknutantiqua` | InknutAntiqua-Regular.ttf, InknutAntiqua-Bold.ttf | Regular, Bold | OFL 1.1 | 393,736 / 398,368 B | d46c7420b1e5fedc / 222a233da5225535 |
| 134 | Literata | `literata` | Literata-Variable.ttf | 200–900 | OFL 1.1 | 955,132 B | b41138c9373112f3 |
| 135 | Crimson Pro | `crimsonpro` | CrimsonPro-Variable.ttf | 200–900 | OFL 1.1 | 246,324 B | 16aa9fb7300a9363 |

### Decorative Creative

| # | Font | id | Files | Weights | Licence | Size | SHA-256 (first 16) |
|---|---|---|---|---|---|---|---|
| 136 | Bangers | `bangers` | Bangers-Regular.ttf | one | OFL 1.1 | 93,148 B | 4160a7311de93426 |
| 137 | Ranchers | `ranchers` | Ranchers-Regular.ttf | one | OFL 1.1 | 167,420 B | 19568aba8965664d |
| 138 | Creepster | `creepster` | Creepster-Regular.ttf | one | OFL 1.1 | 62,724 B | 402aeb734586c74a |
| 139 | Nosifer | `nosifer` | Nosifer-Regular.ttf | one | OFL 1.1 | 43,272 B | 09c5ac35e34dc7a3 |
| 140 | Press Start 2P | `pressstart2p` | PressStart2P-Regular.ttf | one | OFL 1.1 | 118,204 B | 034c77f1f05ec894 |
| 141 | Silkscreen | `silkscreen` | Silkscreen-Regular.ttf, Silkscreen-Bold.ttf | Regular, Bold | OFL 1.1 | 32,220 / 30,632 B | c845473330b94c20 / 768476aa712d4f5c |
| 142 | Faster One | `fasterone` | FasterOne-Regular.ttf | one | OFL 1.1 | 94,044 B | 382877a3a497c42b |
| 143 | Londrina Solid | `londrinasolid` | LondrinaSolid-Regular.ttf | one | OFL 1.1 | 92,132 B | e82b9b3ee21ccf15 |
| 144 | Bungee Inline | `bungeeinline` | BungeeInline-Regular.ttf | one | OFL 1.1 | 152,376 B | 5a07361627376971 |
| 145 | Chonburi | `chonburi` | Chonburi-Regular.ttf | one | OFL 1.1 | 170,492 B | aa0dac4df08af107 |
| 146 | Grenze | `grenze` | Grenze-Variable.ttf | 100–900 | OFL 1.1 | 139,860 B | 04afa4836bcd41e1 |
| 147 | Fascinate Inline | `fascinateinline` | FascinateInline-Regular.ttf | one | OFL 1.1 | 59,604 B | 413101810fe42052 |
| 148 | Bowlby One | `bowlbyone` | BowlbyOne-Regular.ttf | one | OFL 1.1 | 59,856 B | c46a806d7b51fd49 |
| 149 | Rampart One | `rampartone` | RampartOne-Regular.ttf | one | OFL 1.1 | 3,722,352 B | a4c60ee835175fa1 |
| 150 | Changa | `changa` | Changa-Variable.ttf | 200–800 | OFL 1.1 | 132,140 B | 7c4f7a14d4b70ac8 |
