package t.player;
import android.app.*; import android.content.*; import android.graphics.*; import android.media.*; import android.media.session.*; import android.os.*;
public class Play extends Service {
  /** As real players: it takes a moment, and "play" while it still plays does nothing. Static: this d8 fails on what Java 21 writes for inner ones. */
  static class Buttons extends MediaSession.Callback {
    final Play p; Buttons(Play p){ this.p=p; }
    public void onPause(){ p.h.postDelayed(()->p.go(true),300); }
    public void onPlay(){ if(!p.run) p.h.postDelayed(()->p.go(false),100); } }
  static class Gone extends BroadcastReceiver { final Play p; Gone(Play p){ this.p=p; } public void onReceive(Context c,Intent x){ p.end.run(); } }
  final Handler h=new Handler(Looper.getMainLooper());
  BroadcastReceiver gone; final Runnable end=()->{ run=false; stopSelf(); };
  public void onDestroy(){ run=false; if(gone!=null) unregisterReceiver(gone); if(s!=null) s.release(); }
  void go(boolean pause){ run=!pause; s.setPlaybackState(new PlaybackState.Builder().setState(pause?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING,5000,pause?0f:1f).setActions(PlaybackState.ACTION_PLAY_PAUSE).build());
    if(run&&(th==null||!th.isAlive())){ th=new Thread(this::beat); th.start(); } }
  MediaSession s; volatile boolean run; Thread th;
  public IBinder onBind(Intent i){ return null; }
  public int onStartCommand(Intent i,int f,int id){
    NotificationManager nm=getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel("p","p",NotificationManager.IMPORTANCE_LOW));
    startForeground(1,new Notification.Builder(this,"p").setSmallIcon(android.R.drawable.ic_media_play).build());
    if(s==null){ s=new MediaSession(this,"test"); s.setCallback(new Buttons(this)); }
    String t=i.getStringExtra("title"); String a=i.getStringExtra("artist"); long pos=i.getIntExtra("pos",0); boolean pause=i.getBooleanExtra("pause",false);
    int c1=Color.parseColor(i.hasExtra("c1")?i.getStringExtra("c1"):"#ff7a18"); int c2=Color.parseColor(i.hasExtra("c2")?i.getStringExtra("c2"):"#c2185b");
    Bitmap b=Bitmap.createBitmap(600,600,Bitmap.Config.ARGB_8888); Canvas c=new Canvas(b); Paint p=new Paint(1);
    p.setShader(new LinearGradient(0,0,600,600,c1,c2,Shader.TileMode.CLAMP)); c.drawRect(0,0,600,600,p); p.setShader(null); p.setColor(0xffffe0b0); c.drawCircle(300,260,120,p);
    s.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,t).putString(MediaMetadata.METADATA_KEY_ARTIST,a).putLong(MediaMetadata.METADATA_KEY_DURATION,200000).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,b).build());
    s.setPlaybackState(new PlaybackState.Builder().setState(pause?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING,pos,pause?0f:1f).setActions(PlaybackState.ACTION_PLAY_PAUSE).build());
    s.setActive(true); run=!pause;
    // Never left playing on someone's phone: it ends by itself after four minutes, and as soon as the cable or the car goes
    h.removeCallbacks(end); h.postDelayed(end,240000);
    if(gone==null){ gone=new Gone(this); IntentFilter w=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY); w.addAction(Intent.ACTION_POWER_DISCONNECTED); registerReceiver(gone,w); }
    if(run&&(th==null||!th.isAlive())){ th=new Thread(this::beat); th.start(); }
    return START_NOT_STICKY; }
  void beat(){ int r=44100; AudioTrack at=new AudioTrack(AudioManager.STREAM_MUSIC,r,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT,r,AudioTrack.MODE_STREAM); at.play(); android.util.Log.i("TPLAYER","session "+at.getAudioSessionId()); sendBroadcast(new Intent(android.media.audiofx.AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION,at.getAudioSessionId()).putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME,getPackageName())); short[] bar=new short[r/2];
    for(int n=0;n<bar.length;n++){ double t=n/(double)r; bar[n]=(short)(26000*Math.exp(-t*14)*Math.sin(2*Math.PI*(55*t+ 3*(1-Math.exp(-t*30))))); }
    while(run) at.write(bar,0,bar.length); at.release(); }
}
