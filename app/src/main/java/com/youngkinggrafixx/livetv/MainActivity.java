package com.youngkinggrafixx.livetv;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final int BG=0xff0a110f,PANEL=0xff13201b,GOLD=0xffedc96c,MUTED=0xffa6b8ad;
    private static final String DEFAULT="https://broadcastatlas.com/official.m3u";
    private static final String SPORTS="https://raw.githubusercontent.com/freecasthub/public-iptv/main/sports.m3u";
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ArrayList<Channel> channels=new ArrayList<>(), visible=new ArrayList<>();
    private final HashSet<String> fav=new HashSet<>();
    private LinearLayout root,library,videoPanel;
    private EditText search; private Spinner groups; private ListView list;
    private TextView status,now,count; private Button saved,full;
    private PlayerView view; private ExoPlayer player;
    private Channel current; private int retry=0; private boolean onlySaved=false,fullscreen=false;
    private String source=""; private int request=0;
    private final LinkedHashSet<String> playlistUrls=new LinkedHashSet<>();
    private final LinkedHashSet<String> attempted=new LinkedHashSet<>();
    private static final String JAM="Jamaican TV", TVJ="https://vod2live.univtec.com/manifest/a99a1804-dc83-411f-8c1c-b62f08cdfa59.m3u8", EXTRA="https://raw.githubusercontent.com/freecasthub/public-iptv/main/playlist.m3u";
    private boolean destroyed=false;
    private static final class Channel {
        String name,group,url;
        Channel(String n,String g,String u){name=n;group=g;url=u;}
        String key(){return name+"|"+url;}
        boolean playable(){return valid(url);}
        String identity(){String n=name.toLowerCase(Locale.ROOT);if(n.startsWith("tvj")||n.equals("television jamaica"))return "tvj";if(n.startsWith("cvm tv")||n.equals("cvm television")||n.equals("cvm"))return "cvm";return n.replaceAll("[^a-z0-9]+"," ").trim()+"|"+group.toLowerCase(Locale.ROOT); }
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        fav.addAll(getPreferences(0).getStringSet("favorites",new HashSet<>()));
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        root.setPadding(dp(12),dp(8),dp(12),dp(8));
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,in)->{
            android.graphics.Insets x=in.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(x.left+dp(fullscreen?0:12),x.top+dp(fullscreen?0:8),x.right+dp(fullscreen?0:12),x.bottom+dp(fullscreen?0:8));return in;
        });
        setContentView(root);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        library=new LinearLayout(this);library.setOrientation(LinearLayout.VERTICAL);
        TextView brand=text("YKG LIVE TV & SPORTS",22,GOLD);root.addView(brand);
        videoPanel=new LinearLayout(this);videoPanel.setOrientation(LinearLayout.VERTICAL);root.addView(videoPanel,new LinearLayout.LayoutParams(-1,-2));
        now=text("Select a channel to watch",16,Color.WHITE);videoPanel.addView(now);
        view=new PlayerView(this);view.setBackgroundColor(Color.BLACK);view.setUseController(true);
        videoPanel.addView(view,new LinearLayout.LayoutParams(-1,dp(205)));
        LinearLayout controls=row();videoPanel.addView(controls);
        addButton(controls,"Previous",()->step(-1));addButton(controls,"Next",()->step(1));addButton(controls,"Retry",()->{if(current!=null)play(current,true);});full=addButton(controls,"Full screen",()->toggleFull());
        status=text("No stream selected",12,MUTED);videoPanel.addView(status);
        root.addView(library,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout sourceRow=row();library.addView(sourceRow);
        addButton(sourceRow,"Jamaica",this::showJamaica);addButton(sourceRow,"All TV",()->loadMany(Arrays.asList(DEFAULT,EXTRA)));addButton(sourceRow,"Sports",()->loadUrl(SPORTS));addButton(sourceRow,"Add M3U",this::chooseImport);addButton(sourceRow,"Refresh",()->loadMany(new ArrayList<>(playlistUrls)));
        search=new EditText(this);search.setSingleLine(true);search.setTextColor(Color.WHITE);search.setHintTextColor(MUTED);search.setHint("Search channels or sports");library.addView(search);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){} public void onTextChanged(CharSequence s,int a,int b,int c){filter();} public void afterTextChanged(Editable e){}});
        LinearLayout filters=row();library.addView(filters);groups=new Spinner(this);filters.addView(groups,new LinearLayout.LayoutParams(0,-2,1));saved=addButton(filters,"Favorites",()->{onlySaved=!onlySaved;saved.setText(onlySaved?"Show all":"Favorites");filter();});
        count=text("No channels loaded",12,MUTED);library.addView(count);
        list=new ListView(this);list.setDividerHeight(1);library.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener((p,v,pos,id)->{if(pos<visible.size())play(visible.get(pos),true);});
        list.setOnItemLongClickListener((p,v,pos,id)->{if(pos>=visible.size())return false;Channel c=visible.get(pos);if(!fav.add(c.key()))fav.remove(c.key());getPreferences(0).edit().putStringSet("favorites",new HashSet<>(fav)).apply();filter();toast("Favorites updated");return true;});
        groups.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int i,long id){filter();}public void onNothingSelected(AdapterView<?> p){}});
        String cache=getPreferences(0).getString("source","");
        try{File f=new File(getFilesDir(),"channels.json");if(f.exists()){JSONArray a=new JSONArray(readLimited(new FileInputStream(f)));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);channels.add(new Channel(o.getString("name"),o.getString("group"),o.getString("url")));}source=cache;}}catch(Exception e){channels.clear();}
        playlistUrls.add(DEFAULT);playlistUrls.add(SPORTS);playlistUrls.add(EXTRA);playlistUrls.addAll(getPreferences(0).getStringSet("sources12",new HashSet<>()));if(valid(cache))playlistUrls.add(cache);
        boolean first=!getPreferences(0).getBoolean("loaded12",false);seedJamaica();updateGroups();showJamaica();if(first)loadMany(new ArrayList<>(playlistUrls));else status.setText("Saved channels loaded. TVJ feed may be a replay; CVM needs a direct source.");
    }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(dp(4),dp(5),dp(4),dp(5));return t;}
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);return r;}
    private Button addButton(LinearLayout r,String s,Runnable task){Button b=new Button(this);b.setText(s);b.setTextSize(11);b.setAllCaps(false);b.setTextColor(GOLD);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(2),0,dp(2),0);r.addView(b,new LinearLayout.LayoutParams(0,dp(46),1));b.setOnClickListener(v->task.run());return b;}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void chooseImport(){new AlertDialog.Builder(this).setTitle("Add an authorized IPTV source").setItems(new String[]{"M3U playlist URL","M3U file from phone","Direct HTTPS video / HLS URL"},(d,i)->{if(i==1){Intent x=new Intent(Intent.ACTION_OPEN_DOCUMENT);x.setType("*/*");x.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(x,42);}else inputUrl(i==2);}).show();}
    private void inputUrl(boolean direct){EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);e.setHint("https://...");new AlertDialog.Builder(this).setTitle(direct?"Direct video URL":"Playlist URL").setMessage("Use a source you have permission to watch. HTTPS only.").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Open",(d,w)->{String u=e.getText().toString().trim();if(!valid(u)){toast("Enter a valid HTTPS URL");return;}if(direct)nameStream(u);else loadUrl(u);}).show();}
    @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(r==42&&c==RESULT_OK&&data!=null&&data.getData()!=null){Uri u=data.getData();int seq=++request;status.setText("Reading playlist file…");io.execute(()->{try(InputStream in=getContentResolver().openInputStream(u)){if(in==null)throw new IOException();ArrayList<Channel> parsed=parse(readLimited(in),null);publish(seq,parsed,"local file");}catch(Exception e){fail(seq,"Cannot read this M3U file.");}});}}
    private static boolean valid(String s){try{URI u=new URI(s);return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null;}catch(Exception e){return false;}}
    private void loadUrl(String url){loadMany(Collections.singletonList(url));}
    private void loadMany(List<String> urls){if(urls.isEmpty()){toast("No playlists to refresh");return;}final ArrayList<String> selected=new ArrayList<>();for(String url:urls)if(valid(url))selected.add(url);int seq=++request;status.setText("Updating channel library…");io.execute(()->{ArrayList<Channel> all=new ArrayList<>();ArrayList<String> ok=new ArrayList<>();for(String url:selected){try{ArrayList<Channel> found=download(url);if(!found.isEmpty()){all.addAll(found);ok.add(url);}}catch(Exception ignored){}}ui.post(()->{if(destroyed||seq!=request)return;playlistUrls.addAll(ok);getPreferences(0).edit().putStringSet("sources12",new HashSet<>(playlistUrls)).putBoolean("loaded12",true).apply();if(all.isEmpty()){status.setText("No playlists responded. Saved channels kept.");return;}merge(all);status.setText("Updated "+ok.size()+"/"+selected.size()+" playlists · "+channels.size()+" entries");saveLibrary();});});}
    private ArrayList<Channel> download(String url)throws Exception{HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();try{conn.setConnectTimeout(12000);conn.setReadTimeout(15000);conn.setInstanceFollowRedirects(true);conn.setRequestProperty("User-Agent","YKG-Live-TV/1.2");if(conn.getResponseCode()!=200||!valid(conn.getURL().toString()))throw new IOException();try(InputStream in=conn.getInputStream()){return parse(readLimited(in),conn.getURL().toURI());}}finally{conn.disconnect();}}
    private static String readLimited(InputStream in)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>8*1024*1024)throw new IOException("Too large");out.write(b,0,n);}return new String(out.toByteArray(),StandardCharsets.UTF_8);}
    private static String attr(String l,String key){Matcher m=Pattern.compile(Pattern.quote(key)+"=\"([^\"]*)\"",Pattern.CASE_INSENSITIVE).matcher(l);return m.find()?m.group(1):"";}
    private static ArrayList<Channel> parse(String body,URI base)throws Exception{
        body=body.replace("\uFEFF","");if(!body.trim().startsWith("#EXTM3U"))throw new IOException("Not M3U");
        ArrayList<Channel> a=new ArrayList<>();HashSet<String> seen=new HashSet<>();
        if(body.contains("#EXT-X-")){if(base!=null&&valid(base.toString()))a.add(new Channel("Direct HLS stream","Direct",base.toString()));return a;}
        String name=null,g="Other";for(String raw:body.split("\\r?\\n")){String l=raw.trim();if(l.startsWith("#EXTINF:")){int comma=-1;boolean q=false;for(int i=0;i<l.length();i++){char c=l.charAt(i);if(c=='"')q=!q;else if(c==','&&!q){comma=i;break;}}name=comma>=0?l.substring(comma+1).trim():attr(l,"tvg-name");g=attr(l,"group-title");if(g.isEmpty())g="Other";}
            else if(l.startsWith("#EXTGRP:"))g=l.substring(8).trim();
            else if(!l.isEmpty()&&!l.startsWith("#")){String u=l;try{if(base!=null)u=base.resolve(l).toString();}catch(Exception e){name=null;continue;}if(valid(u)&&seen.add(u)){String n=name==null||name.isEmpty()?"Channel "+(a.size()+1):name;a.add(new Channel(n,g,u));if(a.size()>=5000)break;}name=null;g="Other";}}
        return a;
    }
    private void fail(int seq,String message){ui.post(()->{if(!destroyed&&seq==request){status.setText(message);toast(message);}});}
    private void publish(int seq,ArrayList<Channel> a,String label){if(a.isEmpty()){fail(seq,"No compatible HTTPS streams in this playlist.");return;}ui.post(()->{if(destroyed||seq!=request)return;merge(a);status.setText(a.size()+" entries imported. Saved channels retained.");saveLibrary();});}
    private void seedJamaica(){mergeCore(Arrays.asList(new Channel("TVJ (feed — live unconfirmed)",JAM,TVJ),new Channel("CVM TV",JAM,"")));}
    private void mergeCore(Collection<Channel> incoming){LinkedHashMap<String,Channel> map=new LinkedHashMap<>();for(Channel c:channels)map.put(c.url.isEmpty()?c.identity():c.url,c);for(Channel c:incoming){String id=c.identity();if(id.equals("tvj")||id.equals("cvm"))c.group=JAM;String key=c.url.isEmpty()?id:c.url;if(!map.containsKey(key)||c.url.equals(TVJ))map.put(key,c);}channels.clear();channels.addAll(map.values());boolean cvm=false;for(Channel c:channels)if(c.identity().equals("cvm")&&c.playable())cvm=true;if(cvm){Iterator<Channel> it=channels.iterator();while(it.hasNext()){Channel c=it.next();if(c.identity().equals("cvm")&&!c.playable())it.remove();}}Collections.sort(channels,(a,b)->Boolean.compare(!a.group.equals(JAM),!b.group.equals(JAM)));}
    private void merge(Collection<Channel> a){mergeCore(a);seedJamaica();updateGroups();}
    private void showJamaica(){onlySaved=false;if(saved!=null)saved.setText("Favorites");search.setText("");for(int i=0;i<groups.getCount();i++)if(JAM.equals(groups.getItemAtPosition(i))){groups.setSelection(i);break;}filter();}
    private void nameStream(String url){EditText e=new EditText(this);e.setHint("Channel name (e.g. CVM TV)");new AlertDialog.Builder(this).setTitle("Save direct channel").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Save & play",(d,w)->{String name=e.getText().toString().trim();if(name.isEmpty())name="Direct stream";Channel c=new Channel(name,"Direct",url);merge(Collections.singletonList(c));saveLibrary();play(c,true);}).show();}
    private void saveLibrary(){final ArrayList<Channel> snapshot=new ArrayList<>(channels);io.execute(()->{try{JSONArray json=new JSONArray();for(Channel c:snapshot){JSONObject o=new JSONObject();o.put("name",c.name);o.put("group",c.group);o.put("url",c.url);json.put(o);}File tmp=new File(getFilesDir(),"channels.tmp");try(FileOutputStream f=new FileOutputStream(tmp)){f.write(json.toString().getBytes(StandardCharsets.UTF_8));}tmp.renameTo(new File(getFilesDir(),"channels.json"));}catch(Exception ignored){}});}
    private void updateGroups(){String previous=groups.getSelectedItem()==null?"All categories":groups.getSelectedItem().toString();TreeSet<String> set=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);for(Channel c:channels)set.add(c.group);ArrayList<String> a=new ArrayList<>();a.add("All categories");a.addAll(set);ArrayAdapter<String> ad=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,a);groups.setAdapter(ad);int p=a.indexOf(previous);if(p>=0)groups.setSelection(p);filter();}
    private void filter(){if(list==null||groups==null)return;String q=search.getText().toString().toLowerCase(Locale.ROOT);String group=groups.getSelectedItem()==null?"All categories":groups.getSelectedItem().toString();visible.clear();ArrayList<String> names=new ArrayList<>();for(Channel c:channels){if(onlySaved&&!fav.contains(c.key()))continue;if(!group.equals("All categories")&&!group.equals(c.group))continue;if(!(c.name+" "+c.group).toLowerCase(Locale.ROOT).contains(q))continue;visible.add(c);names.add((fav.contains(c.key())?"★ ":"")+c.name+"  ·  "+c.group+(c.playable()?"":" · Feed needed"));}list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,names){@Override public View getView(int p,View v,android.view.ViewGroup parent){TextView t=(TextView)super.getView(p,v,parent);t.setTextColor(Color.WHITE);t.setTextSize(15);t.setPadding(dp(10),dp(12),dp(10),dp(12));return t;}});count.setText(visible.size()+" channels · Hold a channel to save");}
    private void ensurePlayer(){if(player!=null)return;player=new ExoPlayer.Builder(this).build();view.setPlayer(player);player.addListener(new Player.Listener(){@Override public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY){status.setText("Ready · "+(current==null?"":current.name));retry=0;}else if(state==Player.STATE_BUFFERING)status.setText("Buffering…");else if(state==Player.STATE_ENDED)status.setText("Stream ended. Tap Retry.");}
        @Override public void onPlayerError(PlaybackException error){status.setText("Stream unavailable ("+error.getErrorCodeName()+").");if(retry<2&&current!=null){retry++;Channel expected=current;ExoPlayer active=player;ui.postDelayed(()->{if(!destroyed&&current==expected&&player==active&&player!=null){player.prepare();player.play();}},3000L*retry);}else if(current!=null){Channel alternate=null;for(Channel c:channels)if(c.playable()&&c.identity().equals(current.identity())&&!attempted.contains(c.url)){alternate=c;break;}if(alternate!=null){retry=0;play(alternate,false);status.setText("Trying alternate feed…");}else status.setText("No working backup found. Try another channel.");}}});}
    private void play(Channel c,boolean reset){if(!c.playable()){status.setText("CVM TV: no verified direct feed. Add an authorized direct URL when available.");toast("CVM direct feed not available");return;}current=c;if(reset){retry=0;attempted.clear();}attempted.add(c.url);now.setText(c.name);ensurePlayer();player.setMediaItem(MediaItem.fromUri(c.url));player.prepare();player.play();status.setText("Connecting…");}
    private void step(int delta){if(visible.isEmpty()){toast("No channels in current list");return;}int at=visible.indexOf(current);int next=at<0?0:(at+delta+visible.size())%visible.size();play(visible.get(next),true);}
    private void toggleFull(){fullscreen=!fullscreen;library.setVisibility(fullscreen?View.GONE:View.VISIBLE);root.getChildAt(0).setVisibility(fullscreen?View.GONE:View.VISIBLE);LinearLayout.LayoutParams vp=(LinearLayout.LayoutParams)videoPanel.getLayoutParams();vp.height=fullscreen?0:-2;vp.weight=fullscreen?1:0;videoPanel.setLayoutParams(vp);view.setLayoutParams(new LinearLayout.LayoutParams(-1,fullscreen?0:dp(205),fullscreen?1:0));full.setText(fullscreen?"Exit full screen":"Full screen");setRequestedOrientation(fullscreen?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);getWindow().getDecorView().setSystemUiVisibility(fullscreen?5894:0);root.requestApplyInsets();}
    @Override public void onBackPressed(){if(fullscreen)toggleFull();else super.onBackPressed();}
    @Override protected void onStop(){super.onStop();if(player!=null){player.release();view.setPlayer(null);player=null;}}
    @Override protected void onStart(){super.onStart();if(current!=null&&player==null)play(current,true);}
    @Override protected void onDestroy(){destroyed=true;ui.removeCallbacksAndMessages(null);io.shutdownNow();if(player!=null)player.release();super.onDestroy();}
}
