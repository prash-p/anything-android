# The native methods are found by the names of the class and its methods.
-keep class io.github.prashp.anything.engine.Native { *; }

# The engine calls `read` of the app's text recogniser by its name.
-keep interface io.github.prashp.anything.engine.PageReader { *; }
-keep class * implements io.github.prashp.anything.engine.PageReader { *; }

# ML Kit finds its parts by the names in the manifest and makes them with
# their constructors without arguments. Its own rules keep only the classes,
# which no longer keeps their constructors: without them no text in pictures
# is recognised, and nothing says so.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
