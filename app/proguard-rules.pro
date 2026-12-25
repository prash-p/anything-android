# The native methods are found by the names of the class and its methods.
-keep class io.github.prashp.anything.engine.Native { *; }

# The engine calls `read` of the app's text recogniser by its name.
-keep interface io.github.prashp.anything.engine.PageReader { *; }
-keep class * implements io.github.prashp.anything.engine.PageReader { *; }
