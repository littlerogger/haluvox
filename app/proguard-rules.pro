# A parte nativa da LiteRT procura estas classes pelo nome. Sem a exceção dela, uma placa de vídeo que recusa a IA derruba o
# app em vez de avisar, e ele nunca passa para o processador.
-keep class com.google.ai.edge.litert.LiteRtException { *; }
-keep class com.google.ai.edge.litert.TensorType** { *; }
-keep class com.google.ai.edge.litert.TensorBufferRequirements** { *; }
