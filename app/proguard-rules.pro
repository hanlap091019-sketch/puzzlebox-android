# Keep basic view binding & game models safe
-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature
-dontwarn kotlin.reflect.**

# Keep custom game board views and their XML constructors
-keep public class com.hanlap.puzzlebox.ui.ZoomableBoardView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keep public class com.hanlap.puzzlebox.games.**.*BoardView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
