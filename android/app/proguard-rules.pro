# Keep sherpa-onnx JNI entry points available in release builds.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Room locates the generated database by name when reopening a local script library.
-keep class com.starwish.teleprompter.data.ScriptDatabase { *; }
-keep class com.starwish.teleprompter.data.ScriptDatabase_Impl { *; }
