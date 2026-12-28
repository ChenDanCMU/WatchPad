package watch.pad;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.speech.RecognizerIntent;
import android.widget.Toast;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.function.Supplier;

public final class MainActivity extends Activity {
    private static final int BG = 0xff080f18, TILE = 0xff19283a, INK = 0xffeff6ff,
            MUTED = 0xffa4b9d0, MINT = 0xff65efcb, WARN = 0xffffac92;
    private enum Page { LIST, HOST, DEVICE, FORGET, PAD, KEYS, TEXT }
    private Page page = Page.LIST;
    private final Map<String, Device> devices = new LinkedHashMap<>();
    private String selected, targetName, autoTarget;
    private Supplier<String> notice;
    private Resources ui;
    private boolean chinese;
    private boolean autoEnter;
    private Bundle drafts = new Bundle();
    private TextView sendButton, targetLabel;
    private static final int VOICE = 21;
    private LinearLayout root;
    private TouchPad pad;
    private EditText editor;
    private KdeClient client;
    private int generation, keyTab, alphabet;
    private float scale;

    private final class Device {
        final String id, name, state, code;
        final int detail;
        Device(String id, String name, String state, int detail, String code) {
            this.id = id;
            this.name = TextUtils.isEmpty(name) ? id : name;
            this.state = state;
            this.detail = detail;
            this.code = code;
        }
        String message() {
            return detail == 0 ? code : ui.getString(detail);
        }
        boolean is(String value) { return value.equals(state); }
        String status() {
            if (is("paired")) return ui.getString(R.string.connected);
            if (is("available")) return ui.getString(R.string.available);
            if (is("pairing")) return ui.getString(R.string.pairing);
            return is("offline") ? ui.getString(R.string.offline) : ui.getString(R.string.connection_error);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String system = getResources().getConfiguration().getLocales().get(0).getLanguage();
        setLanguage("zh".equals(getSharedPreferences("ui", MODE_PRIVATE).getString("language", system)));
        if (state != null) {
            drafts = state.getBundle("drafts");
            selected = state.getString("editing");
            targetName = state.getString("targetName");
            if (selected != null) page = Page.TEXT;
        }
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        root = column();
        root.setBackgroundColor(BG);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            float next = Math.min((r-l)/408f, (b-t)/502f);
            if (next > 0 && scale == 0) {
                scale = next;
                root.post(this::render);
            }
        });
        setContentView(root);
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) immersive();
    }

    @Override protected void onStart() {
        super.onStart();
        devices.clear();
        notice = null;
        if (page == Page.TEXT) updateTarget(); else go(Page.LIST);
        int session = ++generation;
        client = new KdeClient(this, (id,name,state,detail,code) -> {
            if (session == generation) update(id,name,state,detail,code);
        });
        autoEnter = true;
        autoTarget = HostChoice.choose(client.lastHost(), client.trustedIds());
        client.start();
    }

    @Override protected void onPause() {
        if (pad != null) pad.release();
        super.onPause();
    }

    @Override protected void onStop() {
        ++generation;
        if (page != Page.TEXT) go(Page.LIST);
        client.close();
        client = null;
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (editor != null) drafts.putString(selected,editor.getText().toString());
        out.putBundle("drafts",drafts);
        if (page==Page.TEXT) {
            out.putString("editing",selected);
            out.putString("targetName",targetName);
        }
    }

    private void update(String id, String name, String state, int detail, String code) {
        if (TextUtils.isEmpty(id)) {
            notice = () -> ui.getString(detail);
            if (page == Page.LIST) render();
            return;
        }
        Device old = devices.get(id);
        Device d = new Device(id, TextUtils.isEmpty(name) && old != null ? old.name : name, state, detail, code);
        if (old != null && d.is(old.state) && d.name.equals(old.name) && d.detail == old.detail && d.code.equals(old.code)) return;
        devices.put(id,d);
        if (page == Page.LIST) {
            if (autoEnter && d.is("paired") && id.equals(autoTarget)) {
                selected = id;
                notice = null;
                go(Page.PAD);
            } else render();
        } else if (id.equals(selected)) {
            if (page == Page.TEXT) {
                targetName = d.name;
                updateTarget();
            } else if (page == Page.DEVICE) {
                if (d.is("paired") && old != null && old.is("pairing")) go(Page.PAD);
                else render();
            } else if (!d.is("paired")) {
                notice = () -> d.name + " · " + (d.message().isEmpty() ? d.status() : d.message());
                go(Page.LIST);
            }
        }
    }

    private void go(Page next) {
        if (pad != null) { pad.release(); pad = null; }
        if (editor != null) {
            drafts.putString(selected,editor.getText().toString());
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(editor.getWindowToken(),0);
            editor = null;
            immersive();
        }
        if (next == Page.PAD) {
            Device d = devices.get(selected);
            if (d != null && d.is("paired")) {
                autoTarget = selected;
                autoEnter = true;
                if (client != null) client.rememberHost(selected);
            }
        } else if (next == Page.HOST || next == Page.DEVICE || next == Page.FORGET) {
            autoEnter = false;
        }
        if (next == Page.LIST) selected = null;
        if (next == Page.TEXT) targetName = devices.get(selected).name;
        page = next;
        render();
    }

    @Override public void onBackPressed() {
        switch (page) {
            case LIST: super.onBackPressed(); break;
            case TEXT:
                if (connected()) go(Page.KEYS);
                else { autoEnter = false; go(Page.LIST); }
                break;
            case KEYS: go(Page.PAD); break;
            case PAD: break;
            case FORGET: go(Page.DEVICE); break;
            default:
                autoEnter = false;
                go(Page.LIST);
        }
    }

    private void render() {
        if (scale == 0) return;
        root.removeAllViews();
        root.setPadding(px(16),px(24),px(16),px(26));
        Device d = devices.get(selected);
        switch (page) {
            case LIST: discovery(); break;
            case HOST: hostInput(); break;
            case DEVICE: case FORGET: device(d); break;
            case PAD: touch(); break;
            case KEYS: keyboard(); break;
            case TEXT: input(); break;
        }
    }

    private void setLanguage(boolean useChinese) {
        chinese = useChinese;
        Configuration config = new Configuration(getResources().getConfiguration());
        config.setLocale(chinese ? Locale.SIMPLIFIED_CHINESE : Locale.US);
        ui = createConfigurationContext(config).getResources();
        setTitle(ui.getString(R.string.app_name));
    }

    private void switchLanguage() {
        autoEnter = false;
        setLanguage(!chinese);
        getSharedPreferences("ui", MODE_PRIVATE).edit().putString("language", chinese ? "zh" : "en").apply();
        render();
    }

    private void discovery() {
        LinearLayout head = row(58);
        head.setPadding(px(14),0,px(14),0);
        cell(head,oneLine(ui.getString(R.string.devices),24,INK),4);
        cell(head,button(ui.getString(R.string.switch_language),TILE,this::switchLanguage),2);
        cell(head,button(ui.getString(R.string.refresh),MINT,() -> {
            notice = () -> ui.getString(R.string.searching);
            render();
            client.refresh();
        }),3);
        add(root,label(notice == null ? ui.getString(R.string.network_hint) : notice.get(),18,MUTED),48);
        LinearLayout list = scrolling();
        if (devices.isEmpty()) {
            add(list,label("◎",64,MINT),100);
            add(list,button(ui.getString(R.string.manual_host),MINT,() -> go(Page.HOST)),62);
            add(list,label(ui.getString(R.string.setup_hint),20,MUTED),85);
        }
        for (Device d : devices.values()) {
            LinearLayout item = column();
            item.setBackground(surface(TILE));
            item.setPadding(px(12),px(5),px(12),px(5));
            add(item,oneLine(d.name,23,INK),40);
            add(item,oneLine(d.status() + "   ·   " + suffix(d.id),18,
                    d.is("offline") || d.is("error") ? WARN : MINT),32);
            item.setOnClickListener(v -> {
                selected = d.id; notice = null;
                go(d.is("paired") ? Page.PAD : Page.DEVICE);
            });
            item.setOnLongClickListener(v -> {
                selected = d.id; notice = null;
                go(Page.DEVICE);
                return true;
            });
            add(list,item,82);
            add(list,new View(this),9);
        }
        if (!devices.isEmpty()) add(list,button(ui.getString(R.string.manual_host),TILE,() -> go(Page.HOST)),62);
    }

    private void hostInput() {
        header(ui.getString(R.string.host_title));
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setShowSoftInputOnFocus(false);
        field.setGravity(Gravity.CENTER);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(26));
        field.setHint(ui.getString(R.string.host_hint));
        field.setText(client.host());
        field.setSelection(field.length());
        add(root,field,70);
        String[] keys = {"1","2","3","4","5","6","7","8","9",".","0",ui.getString(R.string.backspace)};
        for (int i=0;i<4;i++) {
            LinearLayout line = row(58);
            for (int j=0;j<3;j++) {
                boolean backspace = i*3+j == keys.length-1;
                String key = keys[i*3+j];
                cell(line,button(key,TILE,() -> {
                    int a = Math.min(field.getSelectionStart(),field.getSelectionEnd());
                    int b = Math.max(field.getSelectionStart(),field.getSelectionEnd());
                    if (backspace) field.getText().delete(a==b ? Math.max(0,a-1) : a,b);
                    else field.getText().replace(a,b,key);
                }),1);
            }
        }
        LinearLayout bar = row(65);
        cell(bar,button(ui.getString(R.string.clear),TILE,() -> { field.setText(""); field.setSelection(0); }),1);
        cell(bar,button(ui.getString(R.string.save_search),MINT,() -> {
            String ip = field.getText().toString().trim();
            if (!client.setHost(ip)) {
                Toast.makeText(this,ui.getString(R.string.invalid_host),Toast.LENGTH_SHORT).show();
                return;
            }
            notice = () -> ui.getString(ip.isEmpty() ? R.string.host_cleared : R.string.searching);
            go(Page.LIST);
        }),2);
    }

    private String suffix(String id) { return id.substring(Math.max(0,id.length()-8)); }

    private void device(Device d) {
        header(page == Page.FORGET ? ui.getString(R.string.unpair) : d.status());
        LinearLayout info = scrolling();
        add(info,label(d.name,26,INK),-2);
        add(info,label(ui.getString(R.string.device_id, suffix(d.id)),17,MUTED),40);
        if (page == Page.FORGET) {
            add(info,label(ui.getString(R.string.unpair_warning),20,WARN),75);
            add(root,button(ui.getString(R.string.confirm_unpair),WARN,() -> { drafts.remove(d.id); go(Page.LIST); client.unpair(d.id); }),62);
        } else {
            if (d.is("pairing")) add(info,label(ui.getString(R.string.check_code),20,MUTED),52);
            if (!d.message().isEmpty()) add(info,label(d.message(),23,MINT),-2);
            if (d.is("paired")) {
                add(root,button(ui.getString(R.string.unpair),WARN,() -> go(Page.FORGET)),55);
                add(root,new View(this),9);
                add(root,button(ui.getString(R.string.open_pad),MINT,() -> go(Page.PAD)),66);
            } else if (d.is("available")) {
                add(root,button(ui.getString(R.string.request_pair),MINT,() -> client.pair(d.id)),65);
            } else if (!d.is("pairing")) {
                add(root,button(ui.getString(R.string.search_again),MINT,() -> { go(Page.LIST); client.refresh(); }),65);
            }
        }
    }

    // KDE Connect mousepad.request, matching plugins/mousepad/windowsremoteinput.cpp.
    private void send(Object... fields) {
        Device d = devices.get(selected);
        if (client == null || d == null || !d.is("paired")) return;
        JSONObject body = new JSONObject();
        try {
            for (int i=0; i<fields.length; i+=2) body.put((String)fields[i],fields[i+1]);
        } catch (JSONException e) { throw new IllegalArgumentException(e); }
        client.send(selected,body);
    }

    private void touch() {
        root.setPadding(0,0,0,0);
        pad = new TouchPad(this,scale,this::send,() -> go(Page.KEYS),() -> {
            autoEnter = false;
            go(Page.LIST);
        });
        fill(pad);
    }

    private void keyboard() {
        header(ui.getString(R.string.instant_keys));
        LinearLayout tabs = row(61);
        String[] titles = ui.getStringArray(R.array.key_tabs);
        for (int i=0;i<titles.length;i++) {
            int tab = i;
            cell(tabs,button(titles[i],keyTab==i ? MINT : TILE,() -> { keyTab=tab; render(); }),1);
        }
        String[] names = ui.getStringArray(R.array.key_names);
        int[] codes = {14,5,1,4,7,6,2,0,12,8,9,13};
        String[] shortcuts = ui.getStringArray(R.array.shortcuts);
        if (keyTab==3) {
            LinearLayout grid = column();
            fill(grid);
            drawLetters(grid);
        } else for (int i=0;i<12;i+=3) {
            LinearLayout line = row(65);
            for (int j=i;j<i+3;j++) {
                int k = j;
                String name = keyTab==0 ? names[k] : keyTab==1 ? shortcuts[k] : "F"+(k+1);
                cell(line,button(name,TILE,() -> {
                    if (keyTab==1) {
                        if (k==10) send("alt",true,"specialKey",2);
                        else if (k==11) send("super",true,"key","d");
                        else send("ctrl",true,"key","acvxzysftw".substring(k,k+1));
                    } else if (keyTab==0 && codes[k]==0) send("key"," ");
                    else send("specialKey",keyTab==0 ? codes[k] : 21+k);
                }),1);
            }
        }
        LinearLayout bottom = row(66);
        if (keyTab==3) cell(bottom,button(ui.getString(R.string.cycle_keys),TILE,() -> { alphabet=(alphabet+1)%3; render(); }),1);
        cell(bottom,button(ui.getString(R.string.edit_text),MINT,() -> go(Page.TEXT)),2);
    }

    private void input() {
        LinearLayout top = row(61);
        targetLabel = oneLine("",18,MINT);
        cell(top,targetLabel,2);
        cell(top,button(ui.getString(R.string.voice),TILE,this::voice),1);
        editor = new EditText(this);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.setMaxLines(3);
        editor.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        editor.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setTextColor(INK);
        editor.setHintTextColor(MUTED);
        editor.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(22));
        editor.setHint(ui.getString(R.string.editor_hint));
        editor.setPadding(px(12),0,px(12),0);
        editor.setBackground(surface(TILE));
        String draft = drafts.getString(selected,"");
        editor.setText(draft);
        editor.setSelection(draft.length());
        add(root,editor,98);
        LinearLayout grid = column();
        fill(grid);
        drawLetters(grid);
        LinearLayout bar = row(65);
        cell(bar,button(ui.getString(R.string.cycle_keys),TILE,() -> { alphabet=(alphabet+1)%3; drawLetters(grid); }),1);
        cell(bar,button(ui.getString(R.string.space),TILE,() -> insert(" ")),1);
        cell(bar,button(ui.getString(R.string.backspace),TILE,() -> insert("")),1);
        sendButton = button(ui.getString(R.string.send),MINT,() -> {
            String text = editor.getText().toString();
            if (!connected()) { client.refresh(); return; }
            if (!text.isEmpty()) {
                send("key",text);
                // KDE Connect has no desktop insertion confirmation. Keep text available for retry.
                editor.selectAll();
                Toast.makeText(this,ui.getString(R.string.send_notice),Toast.LENGTH_SHORT).show();
            }
        });
        cell(bar,sendButton,1);
        updateTarget();
    }

    private boolean connected() {
        Device d = devices.get(selected);
        return client!=null && d!=null && d.is("paired");
    }

    private void updateTarget() {
        if (editor == null) return;
        targetLabel.setText(connected() ? "● " + targetName : ui.getString(R.string.offline_target, targetName));
        targetLabel.setTextColor(connected() ? MINT : WARN);
        sendButton.setText(connected() ? ui.getString(R.string.send) : ui.getString(R.string.reconnect));
    }

    private void voice() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,ui.getString(R.string.speech_language));
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT,ui.getString(R.string.speech_prompt));
        try {
            startActivityForResult(intent,VOICE);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this,ui.getString(R.string.speech_unavailable),Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code!=VOICE || result!=RESULT_OK || data==null || page!=Page.TEXT) return;
        java.util.ArrayList<String> matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (matches==null || matches.isEmpty() || TextUtils.isEmpty(matches.get(0))) return;
        if (editor!=null) insert(matches.get(0));
        else drafts.putString(selected,drafts.getString(selected,"")+matches.get(0));
    }

    private void insert(String s) {
        int a = Math.min(editor.getSelectionStart(),editor.getSelectionEnd());
        int b = Math.max(editor.getSelectionStart(),editor.getSelectionEnd());
        if (s.isEmpty() && a==b && a>0) a = Character.offsetByCodePoints(editor.getText(),a,-1);
        editor.getText().replace(a,b,s);
        editor.setSelection(a+s.length());
    }

    private void drawLetters(LinearLayout grid) {
        grid.removeAllViews();
        String letters = "abcdefghijklmnopqrstuvwxyz.,@-";
        if (alphabet==1) letters = letters.toUpperCase(java.util.Locale.ROOT);
        if (alphabet==2) letters = "1234567890.,!?@#%&*+-=/:;_()[]";
        for (int i=0;i<30;i+=6) {
            LinearLayout line = new LinearLayout(this);
            grid.addView(line,new LinearLayout.LayoutParams(-1,0,1));
            for (int j=i;j<i+6;j++) {
                String ch = letters.substring(j,j+1);
                cell(line,button(ch,TILE,() -> {
                    if (page==Page.TEXT) insert(ch); else send("key",ch);
                }),1);
            }
        }
    }

    private int px(int n) { return Math.round(n*scale); }
    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    private LinearLayout row(int height) {
        LinearLayout line = new LinearLayout(this);
        add(root,line,height);
        return line;
    }
    private void header(String title) {
        add(root,oneLine(title,23,MINT),63);
    }
    private void add(LinearLayout box, View v, int height) {
        box.addView(v,new LinearLayout.LayoutParams(-1,height<0 ? height : px(height)));
    }
    private void fill(View v) { root.addView(v,new LinearLayout.LayoutParams(-1,0,1)); }
    private LinearLayout scrolling() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = column();
        list.setPadding(px(5),px(12),px(5),px(16));
        scroll.addView(list);
        fill(scroll);
        return list;
    }
    private void cell(LinearLayout line, View v, int weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,-1,weight);
        int gap = px(3);
        lp.setMargins(gap,gap,gap,gap);
        line.addView(v,lp);
    }
    private TextView label(String text, int size, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }
    private TextView oneLine(String text, int size, int color) {
        TextView t = label(text,size,color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    private RippleDrawable surface(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(px(18));
        shape.setColor(color);
        return new RippleDrawable(ColorStateList.valueOf(0x5588dcff),shape,null);
    }
    private TextView button(String text, int color, Runnable action) {
        TextView t = oneLine(text,21,color==TILE ? INK : BG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setAutoSizeTextTypeUniformWithConfiguration(px(15),px(21),1,TypedValue.COMPLEX_UNIT_PX);
        t.setBackground(surface(color));
        t.setOnClickListener(v -> { if (v.isAttachedToWindow() && client!=null) action.run(); });
        return t;
    }
}
