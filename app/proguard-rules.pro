# Keep every class of the app as written: RootMain is started by name through app_process,
# and nothing here is big enough to be worth shrinking.
-keep class ovtk.bikebuddy.** { *; }
-dontobfuscate
