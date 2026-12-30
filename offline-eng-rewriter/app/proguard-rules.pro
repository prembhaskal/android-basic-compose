# Keep ML Kit GenAI Rewriting & LiteRT-LM classes intact if R8 minifies release builds
-keep class com.google.mlkit.genai.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
