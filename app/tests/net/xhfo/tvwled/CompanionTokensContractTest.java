package net.xhfo.tvwled;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Host contracts for private-LAN companion pair + hashed token verify. */
public final class CompanionTokensContractTest {
    private static int passed;

    private static void check(boolean value,String label){
        if(!value)throw new AssertionError(label);
        passed++;
    }

    private static final class MemoryPreferences implements SharedPreferences {
        private final Map<String,Object> values=new HashMap<>();
        @Override public synchronized Map<String,?> getAll(){return new HashMap<>(values);}
        @Override public synchronized String getString(String key,String fallback){Object value=values.get(key);return value instanceof String?(String)value:fallback;}
        @SuppressWarnings("unchecked") @Override public synchronized Set<String> getStringSet(String key,Set<String> fallback){Object value=values.get(key);return value instanceof Set?(Set<String>)value:fallback;}
        @Override public synchronized int getInt(String key,int fallback){Object value=values.get(key);return value instanceof Integer?(Integer)value:fallback;}
        @Override public synchronized long getLong(String key,long fallback){Object value=values.get(key);return value instanceof Long?(Long)value:fallback;}
        @Override public synchronized float getFloat(String key,float fallback){Object value=values.get(key);return value instanceof Float?(Float)value:fallback;}
        @Override public synchronized boolean getBoolean(String key,boolean fallback){Object value=values.get(key);return value instanceof Boolean?(Boolean)value:fallback;}
        @Override public synchronized boolean contains(String key){return values.containsKey(key);}
        @Override public synchronized Editor edit(){return new MemoryEditor();}
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener){}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener){}
        private final class MemoryEditor implements Editor {
            private final Map<String,Object> changed=new HashMap<>();
            @Override public Editor putString(String key,String value){changed.put(key,value);return this;}
            @Override public Editor putStringSet(String key,Set<String> value){changed.put(key,value);return this;}
            @Override public Editor putInt(String key,int value){changed.put(key,value);return this;}
            @Override public Editor putLong(String key,long value){changed.put(key,value);return this;}
            @Override public Editor putFloat(String key,float value){changed.put(key,value);return this;}
            @Override public Editor putBoolean(String key,boolean value){changed.put(key,value);return this;}
            @Override public Editor remove(String key){changed.put(key,null);return this;}
            @Override public Editor clear(){changed.clear();return this;}
            @Override public boolean commit(){synchronized(MemoryPreferences.this){
                for(Map.Entry<String,Object> entry:changed.entrySet())
                    if(entry.getValue()==null)values.remove(entry.getKey());else values.put(entry.getKey(),entry.getValue());
                return true;
            }}
            @Override public void apply(){commit();}
        }
    }

    public static void main(String[]args) throws Exception {
        MemoryPreferences prefs=new MemoryPreferences();
        String instance=CompanionTokens.instanceId(prefs);
        check(instance.matches("[a-f0-9]{32}"),"stable instance id shape");
        check(CompanionTokens.instanceId(prefs).equals(instance),"instance id persists");

        JSONObject body=new JSONObject()
            .put("clientId","a1b2c3d4-e5f6-7890-abcd-ef1234567890")
            .put("clientName","小米电视音量")
            .put("platform","macOS")
            .put("protocol",1);
        JSONObject paired=CompanionTokens.pair(prefs,body);
        check(paired.getBoolean("ok"),"pair ok");
        String token=paired.getString("companionToken");
        check(token.matches("[a-f0-9]{64}"),"companion token hex");
        check(paired.getString("tvInstanceId").equals(instance),"pair returns instance");
        check(CompanionTokens.verify(prefs,token),"verify accepts issued token");
        check(!CompanionTokens.verify(prefs,new String(new char[64]).replace('\0','0')),"verify rejects wrong token");
        check(!CompanionTokens.verify(prefs,null),"verify rejects null");

        String stored=prefs.getString("companionClients","");
        check(stored.contains("tokenHash")&&!stored.contains("\"token\":\""+token+"\""),"prefs store hash only");

        JSONObject rotated=CompanionTokens.pair(prefs,body);
        String next=rotated.getString("companionToken");
        check(!next.equals(token),"re-pair rotates token");
        check(CompanionTokens.verify(prefs,next),"new token works");
        check(!CompanionTokens.verify(prefs,token),"old token revoked");

        try{
            CompanionTokens.pair(prefs,new JSONObject().put("clientId","bad").put("protocol",1));
            throw new AssertionError("bad clientId accepted");
        }catch(HttpProtocol.Failure failure){check(failure.status==400,"bad clientId -> 400");}

        try{
            CompanionTokens.pair(prefs,new JSONObject().put("clientId","a1b2c3d4-e5f6-7890-abcd-ef1234567890").put("protocol",99));
            throw new AssertionError("bad protocol accepted");
        }catch(HttpProtocol.Failure failure){check(failure.status==400,"bad protocol -> 400");}

        System.out.println("Companion token contracts passed: "+passed);
    }
}
