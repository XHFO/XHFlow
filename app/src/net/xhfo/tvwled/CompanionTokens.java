package net.xhfo.tvwled;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.Locale;

/** Durable companion credentials for trusted LAN apps (MiTV Volume). */
final class CompanionTokens {
    static final int PROTOCOL=1;
    private static final String CLIENTS_KEY="companionClients";
    private static final String INSTANCE_KEY="tvInstanceId";

    private CompanionTokens(){}

    static String instanceId(SharedPreferences prefs){
        String value=prefs.getString(INSTANCE_KEY,"");
        if(!value.matches("[a-f0-9]{32}")){
            value=randomHex(16);
            if(!prefs.edit().putString(INSTANCE_KEY,value).commit())
                throw new IllegalStateException("电视实例标识未能保存");
        }
        return value;
    }

    static boolean verify(SharedPreferences prefs,String supplied){
        if(supplied==null||!supplied.matches("[a-f0-9]{64}"))return false;
        try{
            byte[] needle=sha256(supplied.getBytes(StandardCharsets.UTF_8));
            JSONObject clients=readClients(prefs);
            Iterator<String> keys=clients.keys();
            while(keys.hasNext()){
                JSONObject row=clients.optJSONObject(keys.next());
                if(row==null)continue;
                String hash=row.optString("tokenHash","");
                if(hash.isEmpty()||!hash.matches("[a-f0-9]{64}"))continue;
                if(MessageDigest.isEqual(needle,hexToBytes(hash)))return true;
            }
        }catch(Exception ignored){}
        return false;
    }

    static JSONObject pair(SharedPreferences prefs,JSONObject body) throws Exception {
        String clientId=body.optString("clientId","").trim().toLowerCase(Locale.ROOT);
        if(!clientId.matches("[a-f0-9-]{8,64}"))throw new HttpProtocol.Failure(400,"clientId 无效");
        String clientName=body.optString("clientName","companion").trim();
        if(clientName.length()>64)clientName=clientName.substring(0,64);
        String platform=body.optString("platform","unknown").trim();
        if(platform.length()>32)platform=platform.substring(0,32);
        int protocol=body.optInt("protocol",PROTOCOL);
        if(protocol!=PROTOCOL)throw new HttpProtocol.Failure(400,"不支持的 companion protocol");
        String token=randomHex(32);
        JSONObject clients=readClients(prefs);
        JSONObject row=new JSONObject()
            .put("tokenHash",toHex(sha256(token.getBytes(StandardCharsets.UTF_8))))
            .put("name",clientName)
            .put("platform",platform)
            .put("protocol",PROTOCOL)
            .put("createdAt",System.currentTimeMillis());
        clients.put(clientId,row);
        if(!prefs.edit().putString(CLIENTS_KEY,clients.toString()).commit())
            throw new IOException("伴侣凭证未能保存");
        return new JSONObject()
            .put("ok",true)
            .put("companionToken",token)
            .put("tvInstanceId",instanceId(prefs))
            .put("protocol",PROTOCOL)
            .put("clientId",clientId);
    }

    private static JSONObject readClients(SharedPreferences prefs) throws Exception {
        String raw=prefs.getString(CLIENTS_KEY,"");
        if(raw==null||raw.isEmpty())return new JSONObject();
        return new JSONObject(raw);
    }

    private static String randomHex(int byteCount){
        byte[] bytes=new byte[byteCount];
        new SecureRandom().nextBytes(bytes);
        return toHex(bytes);
    }

    private static byte[] sha256(byte[] input) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(input);
    }

    private static String toHex(byte[] bytes){
        StringBuilder text=new StringBuilder(bytes.length*2);
        for(byte b:bytes)text.append(String.format(Locale.ROOT,"%02x",b&255));
        return text.toString();
    }

    private static byte[] hexToBytes(String hex){
        byte[] out=new byte[hex.length()/2];
        for(int i=0;i<out.length;i++)
            out[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
        return out;
    }
}
