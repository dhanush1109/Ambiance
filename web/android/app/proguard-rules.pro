# The version for the phones is shrunk (buildTypes.release): the new screens and the libraries they stand on start and move
# faster for it. Everything else stays as it was tested, whole and under its own names.

# Version 1's page works through Capacitor, which finds its plugins, their methods and their permissions by name and by
# annotation. (Without this the dash cam crashed as it opened, 2027-01-01.)
-keep class com.getcapacitor.** { *; }
-keep class com.capacitorjs.** { *; }

# The lights, the music, the sound, the voice, and the car's screen, which Android Auto and the page reach from outside
-keep class !com.ambiance.hycross.ui.**,com.ambiance.hycross.** { *; }
# What is shown on a car's screen travels to the car by the names of its fields
-keep class androidx.car.app.** { *; }

# A fault in the car should say where it was: names stay, and the lines are in the map that tools/release.ps1 keeps with each build
-dontobfuscate
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
