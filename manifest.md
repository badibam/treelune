# manifest — treelune

## dev_base @ 69d6b0f
## universel @ 3d7d28b
- f6a60f3  generated files stay versioned (icon drawables and index, from scripts/generate_icons.py over third_party/lucide): the build must never need the generator or its inputs
## android @ 3d7d28b
! 9b59e58  targetSdk stays 34: target 35+ forces edge-to-edge, every screen to rework and check on a phone
- 9b59e58  screens call the command dispatcher (Coordinator) directly and keep only view state; the dispatcher and its services are the controller layer
## fdroid @ 3d7d28b
## pixel-ui @ 3d7d28b
- 40bc2db  small icons (a zone tile's pieces, readouts) leave the single pixel size: still a whole number of screen pixels per drawing pixel, but not the text's, so that they stay smaller than a tile's icon at every size step
- bfc79b74b  named colours keep a lightness of their own around the register's common one, instead of one lightness and chroma for all: at one, the yellow is a brown
## ia-service-distant @ 3d7d28b
## php-heberge-leger @ 3d7d28b
- 500a48b3  getSiteText has no default: a text missing from one language fails the page, the project allowing no fallback without validation
