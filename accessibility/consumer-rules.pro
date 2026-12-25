# ML Kit creates its registrars by reflection. AGP 9 no longer keeps their constructors implicitly.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
