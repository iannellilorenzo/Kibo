# R8 only removes what is never used. Kibo is open source: hiding its names would save a few KB and
# make every crash report unreadable. The default rules already keep the methods krust implements.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
