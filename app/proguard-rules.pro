-keepattributes *Annotation*,Signature,SourceFile,LineNumberTable
-keepclassmembers enum com.spendflow.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-dontwarn org.jetbrains.annotations.**
