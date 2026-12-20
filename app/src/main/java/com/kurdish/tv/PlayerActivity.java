package com.kurdish.tv;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.*;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.SuperscriptSpan;
import android.util.LruCache;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

/** Kurdish TV+ : IPTV-style player. Opens straight on the channel list, fully remote-controllable. */
public class PlayerActivity extends Activity {

  // ---------- data ----------
  static class Ch { String id="",name="",genre="Live",logo="",url=""; int num; boolean secondary,hd; String key(){return secondary?"smart:"+id:id;} }
  interface IntCb{void run(int i);}
  interface StrCb{void run(String s);}

  static final int[][] THEMES={
    {0xffa23d96,0xff2b5fb3,0xffffd21f},{0xff0f766e,0xff0b3b6e,0xff5eead4},{0xff8a1c2b,0xff1e2a47,0xfffbbf24},{0xff166534,0xff0b2540,0xffa3e635},
    {0xff5b21b6,0xff111827,0xffc084fc},{0xffb45309,0xff1f2937,0xfffcd34d},{0xff0e7490,0xff312e81,0xff67e8f9},{0xff374151,0xff0b0f19,0xffe5e7eb}};
  static final String[] THEME_NAMES={"ئەرخەوانی","تیل","یاقووتی","سەوز","مۆر","ئەمبەر","زەریا","گرافیت"};
  // rowHeight, radius, logo, fillAlpha
  static final int[][] LSTYLES={{50,14,0,0x44},{58,14,1,0x44},{44,8,0,0x66},{66,22,1,0x44},{40,6,0,0x22},{72,18,1,0x55},{54,27,0,0x44},{48,0,0,0x33}};
  static final String[] LSTYLE_NAMES={"کلاسیک","لەگەڵ لۆگۆ","کورت","گەورە","ڕووت","کارت","خڕ","تەخت"};
  static final String[] DAYS={"یەکشەممە","دووشەممە","سێشەممە","چوارشەممە","پێنجشەممە","هەینی","شەممە"};
  static final ExecutorService LOGO_EXEC=Executors.newFixedThreadPool(3);
  static final LruCache<String,Bitmap> LOGO_CACHE=new LruCache<String,Bitmap>(6*1024*1024){@Override protected int sizeOf(String k,Bitmap v){return v.getByteCount();}};

  static final String WAIT="چاوەڕوان بە...", NOSIG="سیگناڵ نییە";
  static final HashMap<String,String> KU=new HashMap<>();
  static{
    String[][] m={{"news","هەواڵ"},{"sports","وەرزش"},{"sport","وەرزش"},{"sport news","هەواڵی وەرزشی"},{"sports news","هەواڵی وەرزشی"},{"family","خێزان"},{"islamic","ئیسلامی"},{"religious","ئایینی"},{"religion","ئایینی"},
      {"kids","منداڵان"},{"children","منداڵان"},{"cartoon","کارتۆن"},{"cartoons","کارتۆن"},{"movies","فیلم"},{"movie","فیلم"},{"films","فیلم"},{"music","میوزیک"},{"documentary","بەڵگەفیلم"},{"documentaries","بەڵگەفیلم"},
      {"entertainment","خۆشی و ئاهەنگ"},{"series","زنجیرە"},{"drama","دراما"},{"comedy","کۆمیدی"},{"general","گشتی"},{"live","ڕاستەوخۆ"},{"kurdish","کوردی"},{"arabic","عەرەبی"},{"turkish","تورکی"},{"persian","فارسی"},
      {"english","ئینگلیزی"},{"culture","کلتووری"},{"lifestyle","شێوازی ژیان"},{"education","فێرکاری"},{"business","بازرگانی"},{"weather","کەشوهەوا"},{"radio","ڕادیۆ"},{"quran","قورئان"},{"other","تر"},{"local","ناوخۆیی"},
      {"international","نێودەوڵەتی"},{"gaming","یاری"},{"health","تەندروستی"},{"cooking","چێشتلێنان"},{"travel","گەشت"},{"shopping","بازاڕ"},{"satellite","ئاسمانی"}};
    for(String[] x:m)KU.put(x[0],x[1]);
  }
  static String kuGenre(String g){if(g==null)return "";String v=KU.get(g.trim().toLowerCase(Locale.ROOT));return v==null?g:v;}
  private final ArrayList<Ch> primary=new ArrayList<>(), secondaryList=new ArrayList<>(), shown=new ArrayList<>();
  private ArrayList<Ch> all=primary;
  private boolean showSecondary=false;
  private Ch current, prev;
  private Set<String> fav=new HashSet<>(), hidden=new HashSet<>(), locked=new HashSet<>(), unlocked=new HashSet<>();
  private JSONObject customNames=new JSONObject();
  private String catFilter="";
  private SharedPreferences prefs;

  // ---------- settings ----------
  private int theme=0, listStyle=1, volStyle=0, bufMode=1;
  private boolean infoWithList=true, numColors=false;

  // ---------- views ----------
  private ExoPlayer player;
  private PlayerView playerView;
  private FrameLayout root;
  private LinearLayout listPanel, infoBar, stateBox, volBox;
  private GridView listView;
  private int cols=1, sortMode=0;
  private boolean playedOnce=false;
  static final String[] SORT_NAMES={"بەپێی ژمارە","بەپێی ناو (A-Z)","بەپێی پۆل","دڵخوازەکان یەکەم"};
  private RowAdapter adapter;
  private EditText search;
  private TextView catBtn, footerText, topBanner, ledView, stateTitle, stateText, numOval, upDown, nameView, liveView, langView, wifiView, clockView, dateView, extraLine, volText, kuMark;
  private TextView bSD,bHD,bFHD,b4K,bH264,bH265,bHDR,bFps,bAAC,bDolby,b51;
  private ImageView logoView;
  private BarView sBar,qBar,fSBar,fQBar,volBar;
  private ProgressBar loading;
  private int panelW;
  private View badgeScroll,row3,colorsRow;
  private boolean compactOn=false;

  // ---------- state ----------
  private final Handler handler=new Handler(Looper.getMainLooper());
  private boolean listVisible=false, infoVisible=false, muted=false, playbackStopped=false, stillDialog=false;
  private int infoState=0, bufSecs=0;
  private long infoHideAt=0, lastBack=0, lastInteract=0, lastWeak=0;
  private String numBuf="";
  private Runnable numCommit, ledHide, volHide, bannerHide;
  private int fitMode=AspectRatioFrameLayout.RESIZE_MODE_FIT;
  private String runtimeBase="", runtimeKey="", currentChannelId="", streamUrl="", sourceApiUrl="", relayUrl="", fallbackUrl="", activePlaybackUrl="", channelTitle="";
  private boolean secondarySource=false, fallbackAttempted=false, directAttempted=false, relayAttempted=false, runtimeRefreshAttempted=false;
  private int networkRetryCount=0;
  private Runnable networkRetryRunnable;

  // ---------- helpers ----------
  int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
  GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
  GradientDrawable stroke(int color,int line,int radius){GradientDrawable d=bg(color,radius);d.setStroke(dp(1),line);return d;}
  GradientDrawable themeBg(int radius,boolean outline){
    int[] t=THEMES[theme];GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{t[0],t[1]});
    d.setCornerRadius(dp(radius));if(outline)d.setStroke(dp(2),t[2]);return d;}
  TextView tv(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
  LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));}
  void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
  int accent(){return THEMES[theme][2];}
  String fmt2(int n){return String.format(Locale.US,"%02d",n);}

  static class BarView extends View{
    float v=0;int col;Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    BarView(Context c,int col){super(c);this.col=col;}
    void set(float f){f=Math.max(0f,Math.min(1f,f));if(f!=v){v=f;invalidate();}}
    @Override protected void onDraw(Canvas cv){float w=getWidth(),h=getHeight();p.setColor(0x44ffffff);cv.drawRoundRect(0,0,w,h,h/2,h/2,p);p.setColor(col);cv.drawRoundRect(0,0,w*v,h,h/2,h/2,p);}
  }

  // ================= lifecycle =================
  @Override public void onCreate(Bundle b){
    super.onCreate(b);
    prefs=getSharedPreferences("kurdish_tv",0);
    theme=prefs.getInt("theme",0);listStyle=prefs.getInt("lstyle",1);volStyle=prefs.getInt("volStyle",0);bufMode=prefs.getInt("bufMode",1);
    infoWithList=prefs.getBoolean("infoBoth",false);cols=Math.max(1,Math.min(10,prefs.getInt("cols",1)));sortMode=Math.max(0,Math.min(3,prefs.getInt("sort",0)));numColors=prefs.getBoolean("numColors",false);
    fav=new HashSet<>(prefs.getStringSet("favorites",new HashSet<String>()));
    hidden=new HashSet<>();
    locked=new HashSet<>(prefs.getStringSet("locked",new HashSet<String>()));
    try{customNames=new JSONObject(prefs.getString("names","{}"));}catch(Exception ignored){}
    runtimeBase=prefs.getString("tv_runtime_base","");runtimeKey=prefs.getString("tv_runtime_key","");
    getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    hideSystemBars();
    loadPrimary();
    loadSecondaryCache();
    loadSecondaryRemote();
    buildUi();
    applyTheme();
    applyFilter();
    lastInteract=SystemClock.elapsedRealtime();
    Ch start=pickStart();
    listVisible=false;listPanel.setVisibility(View.GONE);layoutInfo();
    if(start!=null){playChannel(start);showCompact();}
    else{setNoSignal("هیچ کەناڵێک نەدۆزرایەوە");}
    refreshRuntime(null,false);
  }
  @Override protected void onResume(){
    super.onResume();hideSystemBars();
    if(playbackStopped&&current!=null){playbackStopped=false;playChannel(current);}
    handler.removeCallbacks(ticker);handler.post(ticker);
  }
  @Override protected void onPause(){super.onPause();stopPlaybackCompletely();}
  @Override protected void onStop(){super.onStop();stopPlaybackCompletely();}
  @Override protected void onDestroy(){stopPlaybackCompletely();super.onDestroy();}
  @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(hasFocus)hideSystemBars();}
  @Override public void onUserInteraction(){lastInteract=SystemClock.elapsedRealtime();}
  @Override public void onBackPressed(){handleBack();}
  private void hideSystemBars(){getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);}

  // ================= data loading =================
  private String nameFor(String key,String orig){String n=customNames.optString(key,"");return n.isEmpty()?orig:n;}
  private void loadPrimary(){
    primary.clear();
    try(InputStream in=getAssets().open("channels.json");ByteArrayOutputStream out=new ByteArrayOutputStream()){
      byte[] buf=new byte[8192];int n;while((n=in.read(buf))>0)out.write(buf,0,n);
      JSONArray a=new JSONObject(out.toString("UTF-8")).getJSONArray("data");
      final HashMap<String,Integer> order=new HashMap<>();
      for(int i=0;i<a.length();i++){
        JSONObject o=a.optJSONObject(i);if(o==null)continue;
        Ch c=new Ch();c.id=o.optString("id");c.name=nameFor(c.id,o.optString("name","TV"));c.genre=o.optString("genre","Live");
        c.logo=o.optString("logo","");c.hd=o.optString("variants","").toLowerCase(Locale.ROOT).contains("hd");
        order.put(c.id,o.optInt("order",999999));primary.add(c);
      }
      Collections.sort(primary,(x,y)->Integer.compare(order.get(x.id),order.get(y.id)));
    }catch(Exception ignored){}
    for(int i=0;i<primary.size();i++)primary.get(i).num=i+1;
    applyOrder(primary,false);
  }
  private String jsonName(JSONObject c){String n=c.optString("name","");if(n.isEmpty()||"null".equals(n))n=c.optString("title","");if(n.isEmpty()||"null".equals(n))n=c.optString("sourceName","TV");return n;}
  private void fillSecondary(JSONArray a){
    ArrayList<Ch> tmp=new ArrayList<>();final HashMap<Ch,Integer> order=new HashMap<>();
    for(int i=0;i<a.length();i++){
      JSONObject o=a.optJSONObject(i);if(o==null)continue;
      Ch c=new Ch();c.secondary=true;
      String id=o.optString("sourceId","");if(id.isEmpty()||"null".equals(id))id=o.optString("id","");c.id=id;
      c.name=nameFor("smart:"+id,jsonName(o));
      String g=o.optString("category","");if(g.isEmpty()||"null".equals(g))g=o.optString("genre","Live");c.genre=g;
      c.url=o.optString("url","").trim();String lg=o.optString("logo","");c.logo="null".equals(lg)?"":lg;c.hd=true;
      order.put(c,o.optInt("sortOrder",Integer.MAX_VALUE));tmp.add(c);
    }
    Collections.sort(tmp,(x,y)->Integer.compare(order.get(x),order.get(y)));
    for(int i=0;i<tmp.size();i++)tmp.get(i).num=i+1;
    applyOrder(tmp,true);
    secondaryList.clear();secondaryList.addAll(tmp);
  }
  private void loadSecondaryCache(){String cached=prefs.getString("smart_api_channels","");if(!cached.isEmpty())try{fillSecondary(new JSONArray(cached));}catch(Exception ignored){}}
  private void loadSecondaryRemote(){
    new Thread(()->{HttpURLConnection c=null;try{
      c=(HttpURLConnection)new URL("https://zhiar-smart-api.vercel.app/api/v1/channels?refresh="+System.currentTimeMillis()).openConnection();
      c.setConnectTimeout(9000);c.setReadTimeout(12000);c.setUseCaches(false);
      if(c.getResponseCode()!=200)throw new IOException("unavailable");
      ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))>0)out.write(b,0,n);}
      Object v=new JSONTokener(out.toString("UTF-8")).nextValue();JSONArray fresh=null;
      if(v instanceof JSONArray)fresh=(JSONArray)v;else if(v instanceof JSONObject){fresh=((JSONObject)v).optJSONArray("data");if(fresh==null)fresh=((JSONObject)v).optJSONArray("channels");}
      if(fresh==null||fresh.length()==0)throw new IOException("empty");
      prefs.edit().putString("smart_api_channels",fresh.toString()).apply();
      final JSONArray f=fresh;
      runOnUiThread(()->{if(isFinishing())return;fillSecondary(f);if(showSecondary)applyFilter();});
    }catch(Exception ignored){}finally{if(c!=null)c.disconnect();}}).start();
  }
  private String normalize(String s){return s==null?"":s.trim().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]","");}
  private String findSecondaryUrl(String name){
    String key=normalize(name);if(key.isEmpty())return "";
    for(Ch c:secondaryList){if(key.equals(normalize(c.name))&&(c.url.startsWith("http://")||c.url.startsWith("https://")))return c.url;}
    return "";
  }
  private Ch pickStart(){
    String id=prefs.getString("last_id","");boolean sec=prefs.getBoolean("last_sec",false);
    ArrayList<Ch> src=sec?secondaryList:primary;
    for(Ch c:src)if(c.id.equals(id)&&!hidden.contains(c.key())){showSecondary=sec;all=src;return c;}
    for(Ch c:primary)if(!hidden.contains(c.key())){showSecondary=false;all=primary;return c;}
    return null;
  }

  // ================= UI =================
  private void buildUi(){
    int sw=getResources().getDisplayMetrics().widthPixels;
    panelW=panelWidthFor(cols);
    root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
    playerView=new PlayerView(this);playerView.setUseController(false);playerView.setShutterBackgroundColor(Color.BLACK);playerView.setKeepContentOnPlayerReset(true);playerView.setResizeMode(fitMode);
    root.addView(playerView,new FrameLayout.LayoutParams(-1,-1));
    final GestureDetector gd=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
      @Override public boolean onDown(MotionEvent e){return true;}
      @Override public boolean onSingleTapConfirmed(MotionEvent e){if(listVisible)hideList();else showList();return true;}
      @Override public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){
        if(a==null||b==null)return false;float dy=b.getY()-a.getY(),dx=b.getX()-a.getX();
        if(Math.abs(dy)>dp(80)&&Math.abs(dy)>Math.abs(dx)*1.5f){tune(dy<0?1:-1);return true;}return false;}
    });
    playerView.setOnTouchListener((v,ev)->{gd.onTouchEvent(ev);return true;});


    buildStateBox();buildListPanel();buildInfoBar();buildOverlays();
    setContentView(root);
  }
  private void buildStateBox(){
    stateBox=new LinearLayout(this);stateBox.setOrientation(1);stateBox.setGravity(Gravity.CENTER);stateBox.setBackground(bg(0xaa000000,16));stateBox.setPadding(dp(26),dp(16),dp(26),dp(16));
    stateTitle=tv(WAIT,20,0xffffffff);stateTitle.setTypeface(Typeface.DEFAULT_BOLD);stateTitle.setGravity(Gravity.CENTER);stateBox.addView(stateTitle);
    loading=new ProgressBar(this);stateBox.addView(loading,lp(36,36));
    stateText=tv("",12,0xffd8d8e8);stateText.setGravity(Gravity.CENTER);stateText.setPadding(0,dp(6),0,0);stateBox.addView(stateText);
    FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);root.addView(stateBox,p);
  }
  private void buildListPanel(){
    listPanel=new LinearLayout(this);listPanel.setOrientation(1);listPanel.setPadding(dp(10),dp(10),dp(10),dp(8));
    FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(panelW,-1,Gravity.LEFT);pp.setMargins(dp(10),dp(10),0,dp(10));root.addView(listPanel,pp);
    LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);
    TextView back=tv("◀",16,0xffffffff);back.setGravity(Gravity.CENTER);back.setOnClickListener(v->hideList());head.addView(back,lp(36,34));
    catBtn=tv("● پۆل",12,0xffffffff);catBtn.setGravity(Gravity.CENTER);catBtn.setPadding(dp(10),dp(4),dp(10),dp(4));catBtn.setBackground(stroke(0x33ffffff,0x66ffffff,16));
    catBtn.setFocusable(true);catBtn.setClickable(true);catBtn.setOnClickListener(v->categoryDialog());
    LinearLayout.LayoutParams cbp=new LinearLayout.LayoutParams(0,dp(32),1);cbp.leftMargin=dp(4);head.addView(catBtn,cbp);
    TextView srcBtn=tv("⇄",16,0xffffffff);srcBtn.setGravity(Gravity.CENTER);srcBtn.setClickable(true);srcBtn.setOnClickListener(v->toggleSource());head.addView(srcBtn,lp(36,34));
    TextView setBtn=tv("⚙",17,0xffffffff);setBtn.setGravity(Gravity.CENTER);setBtn.setClickable(true);setBtn.setOnClickListener(v->openSettings());head.addView(setBtn,lp(36,34));
    listPanel.addView(head);
    LinearLayout srow=new LinearLayout(this);srow.setGravity(Gravity.CENTER_VERTICAL);srow.setPadding(dp(12),0,dp(4),0);srow.setBackground(stroke(0xcc1a1030,accent(),18));
    srow.addView(tv("🔍",13,0xffffffff),lp(26,40));
    search=new EditText(this);search.setSingleLine(true);search.setTextColor(0xffffffff);search.setHintTextColor(0x99ffffff);search.setHint("گەڕان بۆ کەناڵ...");search.setTextSize(13);search.setBackgroundColor(0);search.setPadding(dp(4),0,dp(4),0);
    search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
    search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){applyFilter();}public void afterTextChanged(android.text.Editable e){}});
    srow.addView(search,new LinearLayout.LayoutParams(0,dp(40),1));
    TextView mic=tv("🎤",15,0xffffffff);mic.setGravity(Gravity.CENTER);mic.setClickable(true);mic.setOnClickListener(v->voiceSearch());srow.addView(mic,lp(34,40));
    LinearLayout.LayoutParams sp=lp(-1,42);sp.topMargin=dp(8);sp.bottomMargin=dp(8);listPanel.addView(srow,sp);
    GradientDrawable sel=new GradientDrawable();sel.setColor(0x00000000);sel.setStroke(dp(2),0xffffffff);sel.setCornerRadius(dp(14));
    listView=new GridView(this);listView.setNumColumns(cols);listView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);listView.setVerticalSpacing(dp(6));listView.setHorizontalSpacing(dp(6));listView.setSelector(sel);listView.setDrawSelectorOnTop(true);listView.setVerticalScrollBarEnabled(false);
    adapter=new RowAdapter();listView.setAdapter(adapter);
    listView.setOnItemClickListener((p,v,pos,id)->{if(pos<shown.size()){Ch c=shown.get(pos);if(current!=null&&c.id.equals(current.id)&&c.secondary==current.secondary)hideList();else playChannel(c);}});
    listView.setOnItemLongClickListener((p,v,pos,id)->{if(pos<shown.size())rowMenu(shown.get(pos));return true;});
    listView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){updateFooter(pos);}public void onNothingSelected(AdapterView<?> p){}});
    listView.setOnScrollListener(new AbsListView.OnScrollListener(){
      public void onScrollStateChanged(AbsListView v,int st){}
      public void onScroll(AbsListView v,int first,int visible,int total){if(listView.isInTouchMode()&&total>0)updateFooter(first);}
    });
    listPanel.addView(listView,new LinearLayout.LayoutParams(-1,0,1));
    footerText=tv("",11,0xffffffff);footerText.setPadding(dp(4),dp(6),0,dp(2));listPanel.addView(footerText);
    LinearLayout sq=new LinearLayout(this);sq.setGravity(Gravity.CENTER_VERTICAL);sq.addView(tv("S",11,0xffffffff),lp(16,14));
    fSBar=new BarView(this,0xffffd21f);LinearLayout.LayoutParams b1=new LinearLayout.LayoutParams(0,dp(6),1);b1.rightMargin=dp(8);sq.addView(fSBar,b1);
    sq.addView(tv("Q",11,0xffffffff),lp(16,14));fQBar=new BarView(this,0xff22c55e);sq.addView(fQBar,new LinearLayout.LayoutParams(0,dp(6),1));listPanel.addView(sq);
    TextView legend=tv("● دڵخواز   ● قەبارە   ● سێرڤەر   ● پۆل",9,0xccffffff);legend.setPadding(dp(4),dp(5),0,0);
    SpannableStringBuilder sb=new SpannableStringBuilder(legend.getText());int[] cols={0xffef4444,0xff22c55e,0xfffacc15,0xff3b82f6};int idx=0;
    for(int i=0;i<4;i++){idx=sb.toString().indexOf("●",idx);if(idx<0)break;sb.setSpan(new android.text.style.ForegroundColorSpan(cols[i]),idx,idx+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);idx++;}
    legend.setText(sb);listPanel.addView(legend);
  }
  private TextView badge(String t){TextView b=tv(t,9,0x88ffffff);b.setTypeface(Typeface.DEFAULT_BOLD);b.setGravity(Gravity.CENTER);b.setPadding(dp(7),dp(2),dp(7),dp(2));setBadge(b,false,false);return b;}
  private void setBadge(TextView b,boolean on,boolean highlight){
    if(on){b.setTextColor(highlight?0xff111111:0xff111111);b.setBackground(bg(highlight?accent():0xffffffff,10));}
    else{b.setTextColor(0x88ffffff);b.setBackground(stroke(0x00000000,0x44ffffff,10));}
  }
  private void buildInfoBar(){
    infoBar=new LinearLayout(this);infoBar.setOrientation(1);infoBar.setPadding(dp(12),dp(8),dp(14),dp(8));
    LinearLayout main=new LinearLayout(this);main.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout left=new LinearLayout(this);left.setOrientation(1);left.setGravity(Gravity.CENTER_HORIZONTAL);
    numOval=tv("--",20,0xff111111);numOval.setTypeface(Typeface.DEFAULT_BOLD);numOval.setGravity(Gravity.CENTER);left.addView(numOval,lp(52,32));
    upDown=tv("",9,0xccffffff);upDown.setGravity(Gravity.CENTER);left.addView(upDown);
    main.addView(left,lp(58,-2));
    logoView=new ImageView(this);logoView.setScaleType(ImageView.ScaleType.CENTER_CROP);logoView.setBackground(bg(0x33ffffff,12));logoView.setClipToOutline(true);
    LinearLayout.LayoutParams lgp=lp(52,52);lgp.leftMargin=dp(8);main.addView(logoView,lgp);
    LinearLayout mid=new LinearLayout(this);mid.setOrientation(1);mid.setPadding(dp(10),0,0,0);
    LinearLayout l1=new LinearLayout(this);l1.setGravity(Gravity.CENTER_VERTICAL);
    nameView=tv("",19,0xffffffff);nameView.setTypeface(Typeface.DEFAULT_BOLD);nameView.setSingleLine(true);nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
    l1.addView(nameView,new LinearLayout.LayoutParams(0,-2,1));
    liveView=tv("LIVE",9,0xffffffff);liveView.setTypeface(Typeface.DEFAULT_BOLD);liveView.setPadding(dp(8),dp(2),dp(8),dp(2));liveView.setBackground(bg(0xffe11d48,10));l1.addView(liveView);
    mid.addView(l1);
    HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);hs.setFocusable(false);
    LinearLayout bl=new LinearLayout(this);bl.setGravity(Gravity.CENTER_VERTICAL);
    bSD=badge("SD");bHD=badge("HD");bFHD=badge("FHD");b4K=badge("4K");bH264=badge("H.264");bH265=badge("H.265");bHDR=badge("HDR");bFps=badge("fps");bAAC=badge("AAC");bDolby=badge("Dolby");b51=badge("5.1");
    TextView[] bs={bSD,bHD,bFHD,b4K,bH264,bH265,bHDR,bFps,bAAC,bDolby,b51};
    for(TextView t:bs){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.rightMargin=dp(4);bl.addView(t,p);}
    hs.addView(bl);badgeScroll=hs;LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(4);mid.addView(hs,hp);
    LinearLayout l3=new LinearLayout(this);l3.setGravity(Gravity.CENTER_VERTICAL);l3.setPadding(0,dp(4),0,0);
    langView=tv("",11,0xffeeeeff);l3.addView(langView,new LinearLayout.LayoutParams(0,-2,1));
    wifiView=tv("",11,0xffeeeeff);l3.addView(wifiView);
    TextView s1=tv("S",11,0xffffffff);LinearLayout.LayoutParams s1p=lp(-2,-2);s1p.leftMargin=dp(8);l3.addView(s1,s1p);
    sBar=new BarView(this,0xffffd21f);LinearLayout.LayoutParams sbp=lp(46,6);sbp.leftMargin=dp(4);l3.addView(sBar,sbp);
    TextView q1=tv("Q",11,0xffffffff);LinearLayout.LayoutParams q1p=lp(-2,-2);q1p.leftMargin=dp(8);l3.addView(q1,q1p);
    qBar=new BarView(this,0xff22c55e);LinearLayout.LayoutParams qbp=lp(46,6);qbp.leftMargin=dp(4);l3.addView(qBar,qbp);
    mid.addView(l3);row3=l3;main.addView(mid,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout right=new LinearLayout(this);right.setOrientation(1);right.setGravity(Gravity.CENTER_HORIZONTAL);right.setPadding(dp(8),0,0,0);
    clockView=tv("",20,0xffffffff);clockView.setTypeface(Typeface.DEFAULT_BOLD);right.addView(clockView);dateView=tv("",10,0xffeeeeff);right.addView(dateView);
    main.addView(right,lp(-2,-2));
    infoBar.addView(main);
    extraLine=tv("",10,0xffeeeeff);extraLine.setPadding(0,dp(5),0,0);extraLine.setVisibility(View.GONE);infoBar.addView(extraLine);
    LinearLayout colors=new LinearLayout(this);colors.setGravity(Gravity.CENTER);colors.setPadding(0,dp(6),0,0);
    String[] cl={"دڵخواز","قەبارە","سێرڤەر","پۆل"};int[] cc={0xffef4444,0xff22c55e,0xfffacc15,0xff3b82f6};
    for(int i=0;i<4;i++){
      final int k=i;TextView t=tv("●  "+cl[i],11,0xffffffff);t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(3),dp(10),dp(3));t.setBackground(bg(0x33000000,12));t.setClickable(true);
      SpannableStringBuilder sb=new SpannableStringBuilder(t.getText());sb.setSpan(new android.text.style.ForegroundColorSpan(cc[i]),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);t.setText(sb);
      t.setOnClickListener(v->colorAction(k));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=dp(3);p.rightMargin=dp(3);colors.addView(t,p);
    }
    infoBar.addView(colors);colorsRow=colors;
    FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);ip.setMargins(dp(10),0,dp(10),dp(10));root.addView(infoBar,ip);
    infoBar.setVisibility(View.GONE);
  }
  private void buildOverlays(){
    topBanner=tv("",13,0xffffffff);topBanner.setGravity(Gravity.CENTER);topBanner.setPadding(dp(16),dp(8),dp(16),dp(8));topBanner.setVisibility(View.GONE);
    FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);bp.topMargin=dp(14);root.addView(topBanner,bp);
    ledView=tv("",30,0xffff3b30);ledView.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);ledView.setLetterSpacing(.18f);ledView.setPadding(dp(14),dp(4),dp(14),dp(4));ledView.setBackground(stroke(0xff150000,0xff5a0d0d,10));ledView.setVisibility(View.GONE);
    FrameLayout.LayoutParams lp2=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);lp2.setMargins(0,dp(40),dp(14),0);root.addView(ledView,lp2);
    volBox=new LinearLayout(this);volBox.setOrientation(1);volBox.setGravity(Gravity.CENTER);volBox.setPadding(dp(18),dp(10),dp(18),dp(12));volBox.setBackground(bg(0xcc000000,18));volBox.setVisibility(View.GONE);
    volText=tv("",18,0xffffffff);volText.setGravity(Gravity.CENTER);volBox.addView(volText);
    volBar=new BarView(this,0xff38bdf8);LinearLayout.LayoutParams vb=lp(150,6);vb.topMargin=dp(8);volBox.addView(volBar,vb);
    FrameLayout.LayoutParams vp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);vp.topMargin=dp(24);root.addView(volBox,vp);
  }
  private void applyTheme(){
    listPanel.setBackground(themeBg(22,true));infoBar.setBackground(themeBg(24,false));infoBar.setBackground(themeBg(24,true));
    topBanner.setBackground(themeBg(18,true));
    GradientDrawable oval=new GradientDrawable();oval.setColor(accent());oval.setCornerRadius(dp(18));numOval.setBackground(oval);
    if(adapter!=null)adapter.notifyDataSetChanged();
    for(TextView t:new TextView[]{bSD,bHD,bFHD,b4K,bH264,bH265,bHDR,bFps,bAAC,bDolby,b51})t.setTag(null);
  }

  // ---------- list adapter ----------
  private int panelWidthFor(int c){
    int sw=getResources().getDisplayMetrics().widthPixels;
    if(c<=1)return Math.min(dp(360),(int)(sw*0.46f));
    float frac=Math.min(0.97f,0.46f+0.12f*(c-1));
    return Math.min((int)(sw*frac),dp(360+(c-1)*120));
  }
  private void applyColumns(){
    listView.setNumColumns(cols);panelW=panelWidthFor(cols);
    FrameLayout.LayoutParams pp=(FrameLayout.LayoutParams)listPanel.getLayoutParams();pp.width=panelW;listPanel.setLayoutParams(pp);
    layoutInfo();adapter.notifyDataSetChanged();
    int idx=indexInShown(current);if(idx>=0)listView.setSelection(idx);
  }
  class RowAdapter extends BaseAdapter{
    public int getCount(){return shown.size();}
    public Object getItem(int i){return shown.get(i);}
    public long getItemId(int i){return i;}
    public View getView(int pos,View cv,ViewGroup parent){
      Ch c=shown.get(pos);int[] st=LSTYLES[listStyle];
      if(cols>1){
        boolean cur2=current!=null&&c.id.equals(current.id)&&c.secondary==current.secondary;
        int tw=(panelW-dp(20)-(cols-1)*dp(6))/cols;
        int ls=Math.max(dp(26),Math.min(dp(56),(int)(tw*0.5f)));
        int tsz=tw<dp(80)?9:(tw<dp(120)?11:12);
        LinearLayout t=new LinearLayout(PlayerActivity.this);t.setOrientation(1);t.setGravity(Gravity.CENTER_HORIZONTAL);t.setPadding(dp(4),dp(4),dp(4),dp(4));
        t.setBackground(bg(cur2?0x77ffffff:(((st[3]&0xff)<<24)|0x00ffffff),Math.max(st[1],10)));
        t.setLayoutParams(new AbsListView.LayoutParams(-1,ls+dp(58)));
        LinearLayout top=new LinearLayout(PlayerActivity.this);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView n2=tv(String.valueOf(c.num),tsz,0xccffffff);top.addView(n2,new LinearLayout.LayoutParams(0,-2,1));
        if(fav.contains(c.key()))top.addView(tv("★",tsz+1,accent()));
        t.addView(top,new LinearLayout.LayoutParams(-1,-2));
        ImageView iv2=new ImageView(PlayerActivity.this);iv2.setScaleType(ImageView.ScaleType.CENTER_CROP);iv2.setBackground(bg(0x33ffffff,10));iv2.setClipToOutline(true);
        LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(ls,ls);ilp.topMargin=dp(2);t.addView(iv2,ilp);loadLogo(c.logo,iv2);
        TextView nm=tv(c.name,tsz,0xffffffff);nm.setGravity(Gravity.CENTER);nm.setMaxLines(2);nm.setEllipsize(android.text.TextUtils.TruncateAt.END);if(cur2)nm.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams nlp=new LinearLayout.LayoutParams(-1,-2);nlp.topMargin=dp(3);t.addView(nm,nlp);
        return t;
      }
      LinearLayout row=new LinearLayout(PlayerActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),0,dp(10),0);
      boolean cur=current!=null&&c.id.equals(current.id)&&c.secondary==current.secondary;
      row.setBackground(bg(cur?0x77ffffff:(((st[3]&0xff)<<24)|0x00ffffff),st[1]));
      row.setLayoutParams(new AbsListView.LayoutParams(-1,dp(st[0])));
      TextView num=tv(String.format(Locale.US,"%04d",c.num),13,cur?0xffffffff:0xccffffff);num.setTypeface(Typeface.MONOSPACE);row.addView(num,lp(48,-2));
      if(st[2]==1){ImageView iv=new ImageView(PlayerActivity.this);iv.setScaleType(ImageView.ScaleType.CENTER_CROP);iv.setBackground(bg(0x33ffffff,8));iv.setClipToOutline(true);
        LinearLayout.LayoutParams ip=lp(34,34);ip.rightMargin=dp(8);row.addView(iv,ip);loadLogo(c.logo,iv);}
      SpannableStringBuilder sb=new SpannableStringBuilder(c.name);
      if(c.hd){int s=sb.length();sb.append(" HD");sb.setSpan(new SuperscriptSpan(),s,sb.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);sb.setSpan(new RelativeSizeSpan(.65f),s,sb.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
      TextView name=tv("",15,0xffffffff);name.setText(sb);name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);if(cur)name.setTypeface(Typeface.DEFAULT_BOLD);
      row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      boolean isFav=fav.contains(c.key());
      TextView badge=tv(isFav?"★":"☆",12,isFav?accent():0xffffffff);badge.setGravity(Gravity.CENTER);badge.setBackground(stroke(0x22ffffff,0x88ffffff,12));
      row.addView(badge,lp(24,24));
      return row;
    }
  }
  void loadLogo(final String url,final ImageView iv){
    iv.setTag(url);if(url==null||url.isEmpty()||"null".equals(url))return;
    Bitmap b=LOGO_CACHE.get(url);if(b!=null){iv.setImageBitmap(b);return;}
    LOGO_EXEC.execute(()->{try{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setConnectTimeout(4000);c.setReadTimeout(5000);
      Bitmap bm;try(InputStream in=c.getInputStream()){bm=BitmapFactory.decodeStream(in);}c.disconnect();
      if(bm!=null){LOGO_CACHE.put(url,bm);final Bitmap fb=bm;runOnUiThread(()->{if(url.equals(iv.getTag()))iv.setImageBitmap(fb);});}}catch(Exception ignored){}});
  }

  // ================= filtering / list state =================
  private String catLabel(){return catFilter.isEmpty()?"هەموو کەناڵەکان":(catFilter.equals("★")?"دڵخوازەکان":kuGenre(catFilter));}
  private void applyFilter(){
    String q=search==null?"":search.getText().toString().trim().toLowerCase(Locale.ROOT);
    shown.clear();
    for(Ch c:all){
      if(hidden.contains(c.key()))continue;
      if(catFilter.equals("★")&&!fav.contains(c.key()))continue;
      if(!catFilter.isEmpty()&&!catFilter.equals("★")&&!c.genre.equalsIgnoreCase(catFilter))continue;
      if(!q.isEmpty()&&!c.name.toLowerCase(Locale.ROOT).contains(q)&&!String.valueOf(c.num).equals(q))continue;
      shown.add(c);
    }
    if(sortMode==1)Collections.sort(shown,(a,b)->a.name.compareToIgnoreCase(b.name));
    else if(sortMode==2)Collections.sort(shown,(a,b)->{int g=kuGenre(a.genre).compareToIgnoreCase(kuGenre(b.genre));return g!=0?g:Integer.compare(a.num,b.num);});
    else if(sortMode==3)Collections.sort(shown,(a,b)->{boolean fa=fav.contains(a.key()),fb=fav.contains(b.key());if(fa!=fb)return fa?-1:1;return Integer.compare(a.num,b.num);});
    if(adapter!=null)adapter.notifyDataSetChanged();
    if(catBtn!=null)catBtn.setText("▾ "+catLabel()+(showSecondary?"  (سێرڤەری ٢)":""));
    updateFooter(Math.max(0,indexInShown(current)));
  }
  private int indexInShown(Ch c){if(c==null)return -1;for(int i=0;i<shown.size();i++){Ch x=shown.get(i);if(x.id.equals(c.id)&&x.secondary==c.secondary)return i;}return -1;}
  private void updateFooter(int pos){if(footerText!=null)footerText.setText(catLabel()+"  |  "+(shown.isEmpty()?0:Math.min(pos+1,shown.size()))+"/"+shown.size());}
  private void showList(){
    listVisible=true;listPanel.setVisibility(View.VISIBLE);layoutInfo();
    if(!infoWithList){infoBar.setVisibility(View.GONE);infoVisible=false;}else if(current!=null){applyCompact(false);infoBar.setVisibility(View.VISIBLE);infoVisible=true;infoHideAt=Long.MAX_VALUE;}
    int idx=indexInShown(current);if(idx>=0)listView.setSelection(idx);
    listView.requestFocus();
  }
  private void hideList(){
    listVisible=false;listPanel.setVisibility(View.GONE);layoutInfo();
    InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(imm!=null)imm.hideSoftInputFromWindow(root.getWindowToken(),0);
  }
  private void layoutInfo(){
    FrameLayout.LayoutParams ip=(FrameLayout.LayoutParams)infoBar.getLayoutParams();
    ip.leftMargin=(listVisible&&infoWithList)?panelW+dp(20):dp(10);infoBar.setLayoutParams(ip);
  }
  private void showInfo(boolean autoHide){
    if(current==null)return;
    applyCompact(false);
    infoBar.setVisibility(View.VISIBLE);infoVisible=true;if(infoState==0)infoState=1;
    extraLine.setVisibility(infoState==2?View.VISIBLE:View.GONE);
    infoHideAt=autoHide&&!(listVisible&&infoWithList)?SystemClock.elapsedRealtime()+7000:Long.MAX_VALUE;
    updateInfoBar();
  }
  private void showCompact(){
    if(current==null||listVisible)return;
    applyCompact(true);
    infoBar.setVisibility(View.VISIBLE);infoVisible=true;infoState=0;
    infoHideAt=SystemClock.elapsedRealtime()+3000;updateInfoBar();
  }
  private void applyCompact(boolean c){
    compactOn=c;int v=c?View.GONE:View.VISIBLE;
    badgeScroll.setVisibility(v);row3.setVisibility(v);colorsRow.setVisibility(v);upDown.setVisibility(v);
    if(c)extraLine.setVisibility(View.GONE);
  }
  private void hideInfo(){infoBar.setVisibility(View.GONE);infoVisible=false;infoState=0;}
  private void onInfoKey(){
    if(!infoVisible||compactOn||infoBar.getVisibility()!=View.VISIBLE){infoState=1;showInfo(true);}
    else if(infoState==1){infoState=2;showInfo(true);}
    else hideInfo();
  }
  private void updateInfoBar(){
    if(current==null)return;
    Ch c=current;numOval.setText(fmt2(c.num));
    int idx=all.indexOf(c);int up=idx>=0&&all.size()>0?all.get((idx+1)%all.size()).num:c.num,dn=idx>=0&&all.size()>0?all.get((idx-1+all.size())%all.size()).num:c.num;
    upDown.setText("▲"+fmt2(up)+"  ▼"+fmt2(dn));
    SpannableStringBuilder sb=new SpannableStringBuilder(c.name);
    if(c.hd){int s=sb.length();sb.append(" HD");sb.setSpan(new SuperscriptSpan(),s,sb.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);sb.setSpan(new RelativeSizeSpan(.6f),s,sb.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
    nameView.setText(sb);langView.setText(kuGenre(c.genre)+"  •  "+(c.secondary?"سێرڤەری ٢":"سێرڤەری ١"));
    logoView.setImageDrawable(null);loadLogo(c.logo,logoView);
  }
  private void colorAction(int i){
    if(i==0){catFilter=catFilter.equals("★")?"":"★";applyFilter();showList();toast(catFilter.isEmpty()?"هەموو کەناڵەکان":"تەنها دڵخوازەکان");}
    else if(i==1)cycleZoom();
    else if(i==2)toggleSource();
    else categoryDialog();
  }
  private void toggleSource(){
    if(!showSecondary&&secondaryList.isEmpty()){toast("لیستی سێرڤەری دووەم هێشتا بارنەکراوە");return;}
    showSecondary=!showSecondary;all=showSecondary?secondaryList:primary;catFilter="";
    if(search!=null)search.setText("");applyFilter();showList();toast(showSecondary?"سێرڤەری دووەم":"سێرڤەری یەکەم");
  }
  private void categoryDialog(){
    final ArrayList<String> keys=new ArrayList<>(),names=new ArrayList<>();
    TreeMap<String,Integer> counts=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);int favN=0,total=0;
    for(Ch c:all){if(hidden.contains(c.key()))continue;total++;if(fav.contains(c.key()))favN++;Integer n=counts.get(c.genre);counts.put(c.genre,n==null?1:n+1);}
    keys.add("");names.add("هەمووی  ("+total+")");keys.add("★");names.add("★ دڵخوازەکان  ("+favN+")");
    for(Map.Entry<String,Integer> e:counts.entrySet()){keys.add(e.getKey());names.add(kuGenre(e.getKey())+"  ("+e.getValue()+")");}
    int checked=Math.max(0,keys.indexOf(catFilter));
    new AlertDialog.Builder(this).setTitle("پۆلەکان").setSingleChoiceItems(names.toArray(new String[0]),checked,(d,w)->{d.dismiss();catFilter=keys.get(w);applyFilter();showList();}).setNegativeButton("داخستن",null).show();
  }
  private void voiceSearch(){
    try{Intent i=new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,"ناوی کەناڵ بڵێ...");startActivityForResult(i,77);}
    catch(Exception e){toast("گەڕانی دەنگی لەسەر ئەم ئامێرە بەردەست نییە");}
  }
  @Override protected void onActivityResult(int req,int res,Intent data){
    super.onActivityResult(req,res,data);
    if(req==77&&res==RESULT_OK&&data!=null){ArrayList<String> r=data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);if(r!=null&&!r.isEmpty()){search.setText(r.get(0));showList();}}
  }

  // ================= row menu: favorite / lock / rename / hide =================
  private void saveSets(){prefs.edit().putStringSet("favorites",new HashSet<>(fav)).putStringSet("hidden",new HashSet<>(hidden)).putStringSet("locked",new HashSet<>(locked)).putString("names",customNames.toString()).apply();}
  private void rowMenu(final Ch c){
    final String k=c.key();
    String[] items={fav.contains(k)?"★ لابردن لە دڵخوازەکان":"☆ زیادکردن بۆ دڵخوازەکان","✎ ناوگۆڕین","⇄ گۆڕینی شوێنی کەناڵ"};
    new AlertDialog.Builder(this).setTitle(c.name).setItems(items,(d,w)->{
      if(w==0){if(!fav.add(k))fav.remove(k);saveSets();applyFilter();}
      else if(w==1){
        final EditText e=new EditText(this);e.setText(c.name);e.setSelectAllOnFocus(true);e.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("ناوی نوێ").setView(e).setPositiveButton("پاشەکەوت",(dd,ww)->{String n=e.getText().toString().trim();if(n.isEmpty())return;c.name=n;try{customNames.put(k,n);}catch(Exception ignored){}saveSets();applyFilter();updateInfoBar();}).setNegativeButton("پاشگەزبوونەوە",null).show();
      }else swapDialog(c);
    }).show();
  }
  private void applyOrder(ArrayList<Ch> list,boolean sec){
    String js=prefs.getString(sec?"order_sec":"order_pri","");
    if(js.isEmpty())return;
    try{
      JSONArray a=new JSONArray(js);HashMap<String,Ch> map=new HashMap<>();for(Ch c:list)map.put(c.key(),c);
      ArrayList<Ch> out=new ArrayList<>();
      for(int i=0;i<a.length();i++){Ch c=map.remove(a.optString(i));if(c!=null)out.add(c);}
      for(Ch c:list)if(map.containsKey(c.key()))out.add(c);
      list.clear();list.addAll(out);
    }catch(Exception ignored){}
    for(int i=0;i<list.size();i++)list.get(i).num=i+1;
  }
  private void saveOrder(ArrayList<Ch> list,boolean sec){
    JSONArray a=new JSONArray();for(Ch c:list)a.put(c.key());
    prefs.edit().putString(sec?"order_sec":"order_pri",a.toString()).apply();
  }
  private void swapDialog(final Ch c){
    final ArrayList<Ch> list=c.secondary?secondaryList:primary;
    final EditText e=new EditText(this);e.setInputType(InputType.TYPE_CLASS_NUMBER);e.setGravity(Gravity.CENTER);e.setTextSize(22);e.setHint("1 - "+list.size());
    new AlertDialog.Builder(this).setTitle(c.name+"  (ژمارە "+c.num+")").setMessage("ژمارەی شوێنی نوێ بنووسە. ئەو کەناڵەی لەو شوێنەیە، شوێنی لەگەڵ ئەمە دەگۆڕێت.").setView(e)
      .setPositiveButton("گۆڕین",(d,w)->{
        int n;try{n=Integer.parseInt(e.getText().toString().trim());}catch(Exception ex){n=-1;}
        int i=list.indexOf(c),j=n-1;
        if(i<0||j<0||j>=list.size()){toast("ژمارەکە دروست نییە (1 - "+list.size()+")");return;}
        if(i==j)return;
        Ch other=list.get(j);list.set(i,other);list.set(j,c);
        for(int k=0;k<list.size();k++)list.get(k).num=k+1;
        saveOrder(list,c.secondary);applyFilter();updateInfoBar();
        toast(c.name+" ← ژمارە "+c.num+"  |  "+other.name+" ← ژمارە "+other.num);
      }).setNegativeButton("پاشگەزبوونەوە",null).show();
  }
  private void resetOrder(){
    prefs.edit().remove("order_pri").remove("order_sec").apply();
    String id=current==null?"":current.id;boolean sec=current!=null&&current.secondary;
    loadPrimary();loadSecondaryCache();
    for(Ch c:(sec?secondaryList:primary))if(c.id.equals(id)){current=c;break;}
    applyFilter();updateInfoBar();toast("ڕیزبەندی ڕەسەن گەڕایەوە");
  }
  private void askPin(String title,final StrCb cb){
    final EditText e=new EditText(this);e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);e.setGravity(Gravity.CENTER);e.setTextSize(22);
    new AlertDialog.Builder(this).setTitle(title).setView(e).setPositiveButton("باشە",(d,w)->cb.run(e.getText().toString())).setNegativeButton("پاشگەزبوونەوە",null).show();
  }

  // ================= settings =================
  private void choose(String title,String[] items,int checked,final IntCb cb){
    new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(items,checked,(d,w)->{d.dismiss();cb.run(w);}).setNegativeButton("داخستن",null).show();
  }
  private void colsDialog(){
    LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(24),dp(16),dp(24),dp(8));
    final TextView val=tv("",22,0xffffffff);val.setGravity(Gravity.CENTER);box.addView(val);
    final SeekBar sb=new SeekBar(this);sb.setMax(9);sb.setProgress(cols-1);box.addView(sb,new LinearLayout.LayoutParams(-1,-2));
    TextView hint=tv("١ = لیست  •  زیاتر = کارتی بچووکتر (وەک KurdMax)",11,0xffbbbbbb);hint.setGravity(Gravity.CENTER);hint.setPadding(0,dp(8),0,0);box.addView(hint);
    val.setText(cols+" لە هەر ڕیزێکدا");
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar b,int p,boolean u){val.setText((p+1)+" لە هەر ڕیزێکدا");}
      public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
    new AlertDialog.Builder(this).setTitle("ژمارەی کەناڵ لە هەر ڕیزێکدا").setView(box).setPositiveButton("باشە",(d,w)->{cols=sb.getProgress()+1;prefs.edit().putInt("cols",cols).apply();applyColumns();showList();}).setNegativeButton("داخستن",null).show();
  }
  private void openSettings(){
    String[] items={"🎨 ڕەنگی ڕووکار","☰ ستایلی لیستی کەناڵ","▦ ژمارەی کەناڵ لە هەر ڕیزێکدا: "+cols,"⇅ ڕیزکردنی کەناڵەکان: "+SORT_NAMES[sortMode],"▭ Info Bar لەگەڵ لیست: "+(infoWithList?"بەڵێ":"نەخێر"),"🔊 شێوەی دەنگ (Volume)","①–④ ژمارەکان وەک دوگمە ڕەنگییەکان: "+(numColors?"چالاک":"ناچالاک"),
      "⏱ بارکردنی پەخش","🔍 قەبارەی وێنە","📡 زانیاری سیگناڵ","ℹ زانیاری سیستەم","⚑ ڕاپۆرتی کێشە","↺ گەڕاندنەوەی ڕیزبەندی کەناڵەکان"};
    new AlertDialog.Builder(this).setTitle("ڕێکخستنەکان").setItems(items,(d,w)->{
      switch(w){
        case 0:choose("ڕەنگی ڕووکار",THEME_NAMES,theme,i->{theme=i;prefs.edit().putInt("theme",i).apply();applyTheme();});break;
        case 1:choose("ستایلی لیست",LSTYLE_NAMES,listStyle,i->{listStyle=i;prefs.edit().putInt("lstyle",i).apply();adapter.notifyDataSetChanged();});break;
        case 2:colsDialog();break;
        case 3:choose("ڕیزکردنی کەناڵەکان",SORT_NAMES,sortMode,i->{sortMode=i;prefs.edit().putInt("sort",i).apply();applyFilter();showList();});break;
        case 4:infoWithList=!infoWithList;prefs.edit().putBoolean("infoBoth",infoWithList).apply();if(listVisible)showList();toast(infoWithList?"Info Bar لەگەڵ لیست":"Info Bar بە جیا");break;
        case 5:choose("شێوەی دەنگ",new String[]{"هێڵ","ژمارەی گەورە"},volStyle,i->{volStyle=i;prefs.edit().putInt("volStyle",i).apply();showVolume();});break;
        case 6:numColors=!numColors;prefs.edit().putBoolean("numColors",numColors).apply();toast(numColors?"١ سوور، ٢ سەوز، ٣ زەرد، ٤ شین":"ژمارەکان بۆ گۆڕینی کەناڵن");break;
        case 7:choose("بارکردنی پەخش",new String[]{"کەم (خێراتر)","ئاسایی","زۆر (جێگیرتر)"},bufMode,i->{bufMode=i;prefs.edit().putInt("bufMode",i).apply();stopPlaybackCompletely();playbackStopped=false;handler.removeCallbacks(ticker);handler.post(ticker);if(current!=null)playChannel(current);});break;
        case 8:cycleZoom();break;
        case 9:signalInfo();break;
        case 10:systemInfo();break;
        case 11:sendReport();break;
        case 12:resetOrder();break;
      }
    }).setNegativeButton("داخستن",null).show();
  }
  private void cycleZoom(){
    fitMode=fitMode==AspectRatioFrameLayout.RESIZE_MODE_FIT?AspectRatioFrameLayout.RESIZE_MODE_ZOOM:fitMode==AspectRatioFrameLayout.RESIZE_MODE_ZOOM?AspectRatioFrameLayout.RESIZE_MODE_FILL:AspectRatioFrameLayout.RESIZE_MODE_FIT;
    playerView.setResizeMode(fitMode);toast(fitMode==AspectRatioFrameLayout.RESIZE_MODE_FIT?"Fit":fitMode==AspectRatioFrameLayout.RESIZE_MODE_ZOOM?"Zoom":"Stretch");
  }
  private void signalInfo(){
    StringBuilder sb=new StringBuilder();
    Format vf=player==null?null:player.getVideoFormat(),af=player==null?null:player.getAudioFormat();
    sb.append("کەناڵ: ").append(current==null?"-":current.name).append("\n");
    sb.append("سەرچاوە: ").append(secondarySource?"سێرڤەری ٢ (ڕاستەوخۆ)":"Relay").append("\n");
    if(vf!=null)sb.append("ڤیدیۆ: ").append(vf.width).append("×").append(vf.height).append("  ").append(vf.sampleMimeType).append("  ").append(vf.frameRate>0?Math.round(vf.frameRate)+"fps":"").append("  ").append(vf.bitrate>0?(vf.bitrate/1000)+" kbps":"").append("\n");
    if(af!=null)sb.append("دەنگ: ").append(af.sampleMimeType).append("  ").append(af.channelCount).append("ch  ").append(af.sampleRate).append("Hz\n");
    sb.append("Bandwidth: ").append(String.format(Locale.US,"%.2f Mbps",DefaultBandwidthMeter.getSingletonInstance(this).getBitrateEstimate()/1e6)).append("\n");
    if(player!=null)sb.append("Buffer: ").append(String.format(Locale.US,"%.1f s",player.getTotalBufferedDuration()/1000f)).append("\n");
    int wp=wifiPct();sb.append("Wi-Fi: ").append(wp>=0?wp+"%  ("+wifiRssi()+" dBm)":"نییە / LAN / داتا").append("\n");
    new AlertDialog.Builder(this).setTitle("زانیاری سیگناڵ").setMessage(sb.toString()).setPositiveButton("باشە",null).show();
  }
  private String versionName(){try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception e){return "?";}}
  private String systemText(){
    ActivityManager am=(ActivityManager)getSystemService(ACTIVITY_SERVICE);ActivityManager.MemoryInfo mi=new ActivityManager.MemoryInfo();if(am!=null)am.getMemoryInfo(mi);
    android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
    return "ئامێر: "+Build.MANUFACTURER+" "+Build.MODEL+"\nAndroid: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\nئەپ: Kurdish TV+ v"+versionName()+"\nشاشە: "+dm.widthPixels+"×"+dm.heightPixels+" ("+dm.densityDpi+"dpi)\nRAM: "+(mi.availMem/1048576)+" / "+(mi.totalMem/1048576)+" MB\nکەناڵ: "+primary.size()+" + "+secondaryList.size();
  }
  private void systemInfo(){new AlertDialog.Builder(this).setTitle("زانیاری سیستەم").setMessage(systemText()).setPositiveButton("باشە",null).show();}
  private void sendReport(){
    String crash=getSharedPreferences("crash_report",0).getString("last_crash","");
    String text="Kurdish TV+ report\n"+systemText()+"\nکەناڵ: "+(current==null?"-":current.name)+"\nدۆخ: "+stateText.getText()+(crash.isEmpty()?"":"\n\nLast crash:\n"+crash);
    Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,text);startActivity(Intent.createChooser(i,"ناردنی ڕاپۆرت"));
  }

  // ================= network / status =================
  private int wifiRssi(){try{WifiManager wm=(WifiManager)getApplicationContext().getSystemService(Context.WIFI_SERVICE);WifiInfo wi=wm.getConnectionInfo();return wi==null?-127:wi.getRssi();}catch(Exception e){return -127;}}
  private int wifiPct(){int r=wifiRssi();if(r<=-127||r>=0)return -1;int p=(int)((r+100)*100f/55f);return Math.max(0,Math.min(100,p));}
  private void setTuning(){
    stateTitle.setVisibility(View.VISIBLE);stateText.setVisibility(View.VISIBLE);stateTitle.setText(WAIT);stateTitle.setTextColor(0xffffffff);loading.setVisibility(View.VISIBLE);stateText.setText("");stateBox.setVisibility(View.VISIBLE);
  }
  private void setNoSignal(String why){
    stateTitle.setVisibility(View.VISIBLE);stateText.setVisibility(View.VISIBLE);
    stateTitle.setText(NOSIG);stateTitle.setTextColor(0xffff6b6b);loading.setVisibility(View.GONE);stateText.setText(why);stateBox.setVisibility(View.VISIBLE);
  }
  private void showBanner(String msg,int ms){
    topBanner.setText(msg);topBanner.setVisibility(View.VISIBLE);
    if(bannerHide!=null)handler.removeCallbacks(bannerHide);
    bannerHide=()->topBanner.setVisibility(View.GONE);handler.postDelayed(bannerHide,ms);
  }

  // ================= ticker (1s) =================
  private final Runnable ticker=new Runnable(){public void run(){if(isFinishing())return;try{tick();}catch(Exception ignored){}handler.postDelayed(this,1000);}};
  private void tick(){
    Calendar cal=Calendar.getInstance();
    clockView.setText(fmt2(cal.get(Calendar.HOUR_OF_DAY))+":"+fmt2(cal.get(Calendar.MINUTE)));
    dateView.setText(DAYS[cal.get(Calendar.DAY_OF_WEEK)-1]+"  "+cal.get(Calendar.DAY_OF_MONTH)+"/"+(cal.get(Calendar.MONTH)+1));
    long bps=DefaultBandwidthMeter.getSingletonInstance(this).getBitrateEstimate();int wp=wifiPct();
    wifiView.setText("📶 "+(wp>=0?wp+"%":"LAN/4G")+" · "+String.format(Locale.US,"%.1f Mbps",bps/1e6));
    float s=wp>=0?wp/100f:Math.min(1f,bps/8e6f);float q=player==null?0f:Math.min(1f,player.getTotalBufferedDuration()/8000f);
    sBar.set(s);qBar.set(q);fSBar.set(s);fQBar.set(q);
    updateBadges();
    if(infoState==2&&player!=null){Format vf=player.getVideoFormat();extraLine.setText((vf==null?"":vf.width+"×"+vf.height+"  •  ")+String.format(Locale.US,"%.1f Mbps  •  Buffer %.1fs",bps/1e6,player.getTotalBufferedDuration()/1000f));}
    long now=SystemClock.elapsedRealtime();
    if(infoVisible&&now>infoHideAt&&!(listVisible&&infoWithList))hideInfo();
    // weak internet warning
    if(player!=null&&player.getPlaybackState()==Player.STATE_BUFFERING)bufSecs++;else bufSecs=0;
    if(bufSecs>=5&&now-lastWeak>30000){lastWeak=now;showBanner("⚠ ئینتەرنێتەکەت لاوازە",4000);}
    // "still watching?"
    if(!stillDialog&&now-lastInteract>4L*3600*1000)askStillWatching();
  }
  private void updateBadges(){
    Format vf=player==null?null:player.getVideoFormat(),af=player==null?null:player.getAudioFormat();
    int h=vf==null?0:vf.height;
    setBadge(bSD,h>0&&h<720,true);setBadge(bHD,h>=720&&h<1080,true);setBadge(bFHD,h>=1080&&h<2160,true);bFHD.setText(h>=1080&&h<2160?"FHD "+h+"p":"FHD");setBadge(b4K,h>=2160,true);
    String vm=vf==null||vf.sampleMimeType==null?"":vf.sampleMimeType;
    setBadge(bH264,"video/avc".equals(vm),false);setBadge(bH265,"video/hevc".equals(vm),false);
    setBadge(bHDR,vf!=null&&vf.colorInfo!=null&&(vf.colorInfo.colorTransfer==C.COLOR_TRANSFER_ST2084||vf.colorInfo.colorTransfer==C.COLOR_TRANSFER_HLG),false);
    float fr=vf==null?0f:vf.frameRate;setBadge(bFps,fr>0,false);bFps.setText(fr>0?Math.round(fr)+"fps":"fps");
    String am=af==null||af.sampleMimeType==null?"":af.sampleMimeType;
    setBadge(bAAC,am.contains("mp4a"),false);setBadge(bDolby,am.contains("ac3"),false);setBadge(b51,af!=null&&af.channelCount>=6,false);
  }
  private void askStillWatching(){
    stillDialog=true;
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle("هێشتا سەیر دەکەیت؟").setMessage("چەند کاتژمێرە هیچت نەکردووە. ئەگەر وەڵام نەدەیتەوە پەخش دەوەستێت.").setCancelable(false)
      .setPositiveButton("بەڵێ، بەردەوام",(d,w)->{stillDialog=false;lastInteract=SystemClock.elapsedRealtime();}).create();
    dlg.show();
    handler.postDelayed(()->{if(dlg.isShowing()){dlg.dismiss();finish();}},60000);
  }

  // ================= keys =================
  private void handleBack(){
    View f=getCurrentFocus();
    if(f instanceof EditText){f.clearFocus();InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(imm!=null)imm.hideSoftInputFromWindow(f.getWindowToken(),0);listView.requestFocus();return;}
    if(listVisible){hideList();return;}
    long now=SystemClock.elapsedRealtime();
    if(now-lastBack<2000){finish();return;}
    lastBack=now;toast("دووبارە دوگمەی گەڕانەوە بنێ بۆ دەرچوون");showList();
  }
  @Override public boolean dispatchKeyEvent(KeyEvent e){
    if(e.getAction()!=KeyEvent.ACTION_DOWN)return super.dispatchKeyEvent(e);
    int k=e.getKeyCode();
    if(k==KeyEvent.KEYCODE_BACK){handleBack();return true;}
    View f=getCurrentFocus();
    if(f instanceof EditText){
      if(k==KeyEvent.KEYCODE_DPAD_DOWN){listView.requestFocus();return true;}
      return super.dispatchKeyEvent(e);
    }
    switch(k){
      case KeyEvent.KEYCODE_VOLUME_UP:adjustVolume(1);return true;
      case KeyEvent.KEYCODE_VOLUME_DOWN:adjustVolume(-1);return true;
      case KeyEvent.KEYCODE_VOLUME_MUTE:case KeyEvent.KEYCODE_MUTE:toggleMute();return true;
      case KeyEvent.KEYCODE_MENU:case KeyEvent.KEYCODE_SETTINGS:openSettings();return true;
      case KeyEvent.KEYCODE_INFO:onInfoKey();return true;
      case KeyEvent.KEYCODE_PROG_RED:colorAction(0);return true;
      case KeyEvent.KEYCODE_PROG_GREEN:colorAction(1);return true;
      case KeyEvent.KEYCODE_PROG_YELLOW:colorAction(2);return true;
      case KeyEvent.KEYCODE_PROG_BLUE:colorAction(3);return true;
      case KeyEvent.KEYCODE_CHANNEL_UP:case KeyEvent.KEYCODE_MEDIA_NEXT:tune(1);return true;
      case KeyEvent.KEYCODE_CHANNEL_DOWN:case KeyEvent.KEYCODE_MEDIA_PREVIOUS:tune(-1);return true;
      case KeyEvent.KEYCODE_LAST_CHANNEL:recall();return true;
      case KeyEvent.KEYCODE_GUIDE:case KeyEvent.KEYCODE_TV:showList();return true;
      case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:if(player!=null){if(player.isPlaying())player.pause();else player.play();}return true;
      case KeyEvent.KEYCODE_SEARCH:showList();search.requestFocus();return true;
      default:break;
    }
    int d=digitOf(k);
    if(d>=0){
      if(numColors&&d>=1&&d<=4){colorAction(d-1);return true;}
      onDigit(d);return true;
    }
    if(!listVisible){
      if(k==KeyEvent.KEYCODE_DPAD_UP){tune(1);return true;}
      if(k==KeyEvent.KEYCODE_DPAD_DOWN){tune(-1);return true;}
      if(k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_NUMPAD_ENTER||k==KeyEvent.KEYCODE_DPAD_LEFT){showList();return true;}
      if(k==KeyEvent.KEYCODE_DPAD_RIGHT){onInfoKey();return true;}
    }else{
      if(k==KeyEvent.KEYCODE_DPAD_RIGHT&&f==listView&&cols==1){hideList();return true;}
    }
    return super.dispatchKeyEvent(e);
  }
  private int digitOf(int k){if(k>=KeyEvent.KEYCODE_0&&k<=KeyEvent.KEYCODE_9)return k-KeyEvent.KEYCODE_0;if(k>=KeyEvent.KEYCODE_NUMPAD_0&&k<=KeyEvent.KEYCODE_NUMPAD_9)return k-KeyEvent.KEYCODE_NUMPAD_0;return -1;}
  private void onDigit(int d){
    if(numBuf.isEmpty()&&d==0){recall();return;}
    if(numBuf.length()>=4)numBuf="";
    numBuf+=d;ledView.setText(numBuf);ledView.setVisibility(View.VISIBLE);
    if(numCommit!=null)handler.removeCallbacks(numCommit);
    numCommit=()->commitNumber();handler.postDelayed(numCommit,numBuf.length()>=4?200:1800);
  }
  private void commitNumber(){
    int n;try{n=Integer.parseInt(numBuf);}catch(Exception e){n=-1;}numBuf="";
    if(ledHide!=null)handler.removeCallbacks(ledHide);ledHide=()->ledView.setVisibility(View.GONE);handler.postDelayed(ledHide,500);
    for(Ch c:all)if(c.num==n&&!hidden.contains(c.key())){playChannel(c);showCompact();return;}
    toast("کەناڵی ژمارە "+n+" نەدۆزرایەوە");
  }
  private void recall(){if(prev!=null){playChannel(prev);showCompact();}else toast("کەناڵی پێشوو نییە");}
  private void tune(int dir){
    ArrayList<Ch> vis=new ArrayList<>();for(Ch c:all)if(!hidden.contains(c.key()))vis.add(c);
    if(vis.isEmpty())return;int cur=-1;
    for(int i=0;i<vis.size();i++){Ch c=vis.get(i);if(current!=null&&c.id.equals(current.id)&&c.secondary==current.secondary){cur=i;break;}}
    if(cur<0)cur=0;playChannel(vis.get((cur+dir+vis.size())%vis.size()));showCompact();
  }
  private void adjustVolume(int dir){
    AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE);if(am==null)return;
    am.adjustStreamVolume(AudioManager.STREAM_MUSIC,dir>0?AudioManager.ADJUST_RAISE:AudioManager.ADJUST_LOWER,0);
    if(muted)toggleMute();showVolume();
  }
  private void toggleMute(){muted=!muted;if(player!=null)player.setVolume(muted?0f:1f);showVolume();}
  private void showVolume(){
    AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE);if(am==null)return;
    int max=Math.max(1,am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)),cur=am.getStreamVolume(AudioManager.STREAM_MUSIC);int pct=muted?0:cur*100/max;
    if(volStyle==0){volText.setTextSize(16);volText.setText((muted?"🔇 ":"🔊 ")+pct+"%");volBar.setVisibility(View.VISIBLE);volBar.set(pct/100f);}
    else{volText.setTextSize(38);volText.setText(muted?"🔇":String.valueOf(pct));volBar.setVisibility(View.GONE);}
    volBox.setVisibility(View.VISIBLE);if(volHide!=null)handler.removeCallbacks(volHide);volHide=()->volBox.setVisibility(View.GONE);handler.postDelayed(volHide,1600);
  }

  // ================= playback =================
  private boolean validUrl(String u){return u!=null&&(u.startsWith("http://")||u.startsWith("https://"));}
  private void playChannel(final Ch c){
    if(c==null)return;
    if(current!=null&&!(c.id.equals(current.id)&&c.secondary==current.secondary))prev=current;
    current=c;currentChannelId=c.id;channelTitle=c.name;secondarySource=c.secondary;
    prefs.edit().putString("last_id",c.id).putBoolean("last_sec",c.secondary).apply();
    playedOnce=false;fallbackAttempted=false;directAttempted=false;relayAttempted=false;runtimeRefreshAttempted=false;networkRetryCount=0;
    if(networkRetryRunnable!=null){handler.removeCallbacks(networkRetryRunnable);networkRetryRunnable=null;}
    updateInfoBar();if(adapter!=null)adapter.notifyDataSetChanged();setTuning();
    if(c.secondary){
      relayUrl="";fallbackUrl="";
      if(validUrl(c.url))playDirect(c.url);else setNoSignal("لینکی پەخش بۆ ئەم کەناڵە نییە");
    }else{
      fallbackUrl=findSecondaryUrl(c.name);
      if(!runtimeBase.isEmpty()&&!runtimeKey.isEmpty()){
        relayUrl=runtimeBase+"/stream/"+c.id+".ts?key="+runtimeKey;sourceApiUrl=runtimeBase+"/source/"+c.id+"?key="+runtimeKey;streamUrl=relayUrl;
        playRelay("پەخش دەستپێدەکات");
      }else refreshRuntime(()->playRelay("لینکی نوێ وەرگیرا"),true);
    }
  }
  private void startStream(){if(current!=null)playChannel(current);}
  private void refreshRuntime(final Runnable onSuccess,final boolean showError){
    new Thread(()->{
      HttpURLConnection conn=null;
      try{
        URL url=new URL("https://raw.githubusercontent.com/quranofficial/tv-stream-manager/main/runtime.json?refresh="+System.currentTimeMillis());
        conn=(HttpURLConnection)url.openConnection();conn.setConnectTimeout(12000);conn.setReadTimeout(12000);conn.setUseCaches(false);
        conn.setRequestProperty("Cache-Control","no-cache, no-store, max-age=0");conn.setRequestProperty("Pragma","no-cache");
        int code=conn.getResponseCode();
        if(code!=200)throw new Exception("نەتوانرا لینکی نوێی ستریم وەربگیرێت (HTTP "+code+")");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream in=conn.getInputStream()){byte[] buf=new byte[4096];int n;while((n=in.read(buf))>0)out.write(buf,0,n);}
        JSONObject config=new JSONObject(out.toString("UTF-8"));
        String base=config.optString("base_url","").trim().replaceAll("/+$","");
        String key=config.optString("access_key","").trim();
        final String msg=config.optString("message","").trim();
        URI parsed=new URI(base);String host=parsed.getHost();
        if(!"https".equalsIgnoreCase(parsed.getScheme())||host==null||!host.toLowerCase(Locale.ROOT).endsWith(".trycloudflare.com")||base.toLowerCase(Locale.ROOT).contains("undefined")||base.toLowerCase(Locale.ROOT).contains("null")||key.isEmpty())
          throw new Exception("runtime.json لینکی نادروستی تێدایە؛ تکایە بۆتەکە لە GitHub Actions دووبارە Run بکە.");
        final boolean changed=!base.equals(runtimeBase)||!key.equals(runtimeKey);
        runtimeBase=base;runtimeKey=key;
        prefs.edit().putString("tv_runtime_base",base).putString("tv_runtime_key",key).apply();
        relayUrl=runtimeBase+"/stream/"+currentChannelId+".ts?key="+runtimeKey;
        sourceApiUrl=runtimeBase+"/source/"+currentChannelId+"?key="+runtimeKey;
        runOnUiThread(()->{
          if(isFinishing())return;
          if(!msg.isEmpty()&&!"null".equals(msg))showBanner("📢 "+msg,8000);
          if(onSuccess!=null)onSuccess.run();
        });
      }catch(Exception e){
        final String message=e.getMessage()==null?"هەڵە لە نوێکردنەوەی لینکی ستریم":e.getMessage();
        runOnUiThread(()->{
          if(isFinishing()||!showError)return;
          setNoSignal("نەتوانرا لینکی نوێ وەربگیرێت");
          new AlertDialog.Builder(PlayerActivity.this).setTitle("پەیوەندی بە ستریم").setMessage(message+"\n\nدڵنیابە Telegram TV Bot لە GitHub Actions چالاکە.").setPositiveButton("دووبارە هەوڵبدە",(d,w)->startStream()).setNegativeButton("داخستن",null).show();
        });
      }finally{if(conn!=null)conn.disconnect();}
    }).start();
  }
  private boolean isNetworkFailure(Throwable error){
    for(Throwable t=error;t!=null;t=t.getCause()){
      if(t instanceof UnknownHostException||t instanceof IOException)return true;
      String name=t.getClass().getSimpleName();if(name.contains("UnknownHost")||name.contains("ConnectException"))return true;
    }
    return false;
  }
  private void playDirect(String url){if(isFinishing())return;directAttempted=true;stateText.setText("پەخشی ڕاستەوخۆ...");playUrl(url);}
  private void playRelay(String reason){
    if(isFinishing()||relayAttempted)return;
    relayAttempted=true;stateText.setText(reason);
    if(relayUrl==null||relayUrl.isEmpty()){setNoSignal("هیچ لینکی پەخش بەردەست نییە");return;}
    playUrl(relayUrl);
  }
  private void playUrl(String url){
    if(playbackStopped)return;
    activePlaybackUrl=url;
    if(networkRetryRunnable!=null){handler.removeCallbacks(networkRetryRunnable);networkRetryRunnable=null;}
    if(player==null){
      DefaultHttpDataSource.Factory httpFactory=new DefaultHttpDataSource.Factory().setUserAgent("Mozilla/5.0 TVStreamManager/2.0").setConnectTimeoutMs(8000).setReadTimeoutMs(15000).setAllowCrossProtocolRedirects(true);
      int[][] bm={{1000,8000,400,800},{1500,12000,500,1000},{5000,30000,1500,3000}};int[] b=bm[Math.max(0,Math.min(2,bufMode))];
      LoadControl loadControl=new DefaultLoadControl.Builder().setBufferDurationsMs(b[0],b[1],b[2],b[3]).setPrioritizeTimeOverSizeThresholds(true).build();
      player=new ExoPlayer.Builder(this).setLoadControl(loadControl).setMediaSourceFactory(new DefaultMediaSourceFactory(this).setDataSourceFactory(httpFactory)).build();
      player.setVolume(muted?0f:1f);
      playerView.setPlayer(player);
      player.addListener(new Player.Listener(){
        @Override public void onPlaybackStateChanged(int s){
          if(s==Player.STATE_BUFFERING){loading.setVisibility(View.VISIBLE);stateBox.setVisibility(View.VISIBLE);if(playedOnce){stateTitle.setVisibility(View.GONE);stateText.setVisibility(View.GONE);}else if(!NOSIG.contentEquals(stateTitle.getText()))stateTitle.setText(WAIT);}
          else if(s==Player.STATE_READY){playedOnce=true;networkRetryCount=0;runtimeRefreshAttempted=false;stateBox.setVisibility(View.GONE);}
          else if(s==Player.STATE_ENDED){stateBox.setVisibility(View.GONE);}
        }
        @Override public void onPlayerError(PlaybackException e){
          if(!fallbackAttempted&&!fallbackUrl.isEmpty()&&!activePlaybackUrl.equals(fallbackUrl)){
            fallbackAttempted=true;directAttempted=true;setTuning();stateText.setText("سەرچاوەی سەرەکی کار نەکرد؛ تاقیکردنەوەی سێرڤەری دووەم...");playDirect(fallbackUrl);
          }else if(fallbackAttempted&&activePlaybackUrl.equals(fallbackUrl)){
            setNoSignal("سەرچاوەی یەدەگیش کار نەکرد. دووبارە هەوڵبدە.");
          }else if(directAttempted&&!relayAttempted){playRelay("پەخشی ڕاستەوخۆ کار نەکرد؛ گۆڕین بۆ Relay");}
          else if(isNetworkFailure(e)&&networkRetryCount<2){
            final String retryUrl=activePlaybackUrl;final int attempt=++networkRetryCount;long delay=1000L*(1L<<(attempt-1));
            setTuning();stateText.setText("ئینتەرنێت لاوازە؛ هەوڵی "+attempt+"/2");
            networkRetryRunnable=()->{if(!isFinishing()&&retryUrl.equals(activePlaybackUrl))playUrl(retryUrl);};handler.postDelayed(networkRetryRunnable,delay);
          }else if(!runtimeRefreshAttempted&&isNetworkFailure(e)&&!secondarySource){
            runtimeRefreshAttempted=true;relayAttempted=false;networkRetryCount=0;setTuning();stateText.setText("لینکی ستریم نوێ دەکرێتەوە...");
            refreshRuntime(()->playRelay("لینکی نوێ وەرگیرا"),true);
          }else{
            String detail=PlaybackException.getErrorCodeName(e.errorCode);Throwable cause=e.getCause();
            if(cause!=null&&cause.getMessage()!=null)detail+=": "+cause.getMessage();
            setNoSignal("هەڵە: "+detail);
          }
        }
      });
    }
    setTuning();stateText.setText(stateText.getText());
    String low=url.toLowerCase(Locale.ROOT);
    MediaItem item=new MediaItem.Builder().setUri(url).setMimeType(low.contains(".m3u8")?MimeTypes.APPLICATION_M3U8:low.contains(".mpd")?MimeTypes.APPLICATION_MPD:MimeTypes.VIDEO_MP2T).build();
    if(low.contains(".m3u8")){
      DefaultHttpDataSource.Factory hf=new DefaultHttpDataSource.Factory().setUserAgent("Mozilla/5.0 TVStreamManager/2.0").setConnectTimeoutMs(8000).setReadTimeoutMs(15000).setAllowCrossProtocolRedirects(true);
      player.setMediaSource(new HlsMediaSource.Factory(hf).setAllowChunklessPreparation(false).createMediaSource(item));
    }else player.setMediaItem(item);
    player.prepare();player.play();
  }
  private void stopPlaybackCompletely(){
    playbackStopped=true;
    handler.removeCallbacksAndMessages(null);networkRetryRunnable=null;activePlaybackUrl="";
    if(playerView!=null)playerView.setPlayer(null);
    if(player!=null){try{player.stop();player.clearMediaItems();}catch(Exception ignored){}player.release();player=null;}
  }
}
