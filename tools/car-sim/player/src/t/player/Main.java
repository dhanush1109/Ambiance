package t.player;
import android.app.Activity; import android.content.Intent; import android.os.Bundle;
public class Main extends Activity { public void onCreate(Bundle b){ super.onCreate(b); startForegroundService(new Intent(this, Play.class).putExtras(getIntent())); finish(); } }
