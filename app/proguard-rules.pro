# Room, Hilt, Compose et kotlinx.serialization fournissent leurs propres règles R8.
# Ajouter ici uniquement ce que ces bibliothèques ne couvrent pas.

# ML Kit (ticket de caisse) crée ces classes par réflexion. La règle de firebase-components garde la classe
# mais pas son constructeur, que R8 retire : la lecture plantait en release seulement.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
