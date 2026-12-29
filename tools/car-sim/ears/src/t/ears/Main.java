package t.ears;
import android.app.Activity; import android.os.Bundle;
public class Main extends Activity { @Override public void onCreate(Bundle b){ super.onCreate(b); android.widget.TextView t=new android.widget.TextView(this); t.setText("Testing speech recognition. This app goes away again."); t.setPadding(60,200,60,60); setContentView(t); } }
