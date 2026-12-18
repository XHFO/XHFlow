package net.xhfo.tvwled;

import org.json.JSONObject;
import java.net.InetAddress;
import java.util.HashMap;

public class InputSwitchTest {
    public static void main(String[] args) throws Exception {
        DisplayEnvironment.Source[] inputs = {new DisplayEnvironment.Source("24","HDMI 2"),
            new DisplayEnvironment.Source("34","内置")};
        if (InputSwitch.target(new JSONObject().put("id","24"),inputs)!=24) throw new AssertionError();
        if (InputSwitch.target(new JSONObject().put("id","34"),inputs)!=34) throw new AssertionError();
        for (Object id : new Object[]{"99","30","024",24,"",true}) {
            try { InputSwitch.target(new JSONObject().put("id",id), inputs); throw new AssertionError(); }
            catch (HttpProtocol.Failure expected) { if (expected.status!=400) throw expected; }
        }
        HashMap<String,String> headers = new HashMap<>();
        headers.put("host","localhost:8768");
        HttpProtocol.Request req = new HttpProtocol.Request("POST","/api/input",headers,new byte[0]);
        InetAddress local = InetAddress.getLoopbackAddress();
        try { HttpProtocol.authorize(req,"secret",null,8768,local,false); throw new AssertionError(); }
        catch (HttpProtocol.Failure expected) { if (expected.status!=401) throw expected; }
        HttpProtocol.authorize(req,"secret",null,8768,local,true);
    }
}
