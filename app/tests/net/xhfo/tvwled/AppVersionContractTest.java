package net.xhfo.tvwled;

import org.json.JSONObject;

public class AppVersionContractTest {
    public static void main(String[] args) throws Exception {
        JSONObject status=new JSONObject().put("supportsInputSwitch",true);
        ConfigServer.appendAppVersion(status,null,0);
        ConfigServer.appendAppVersion(status," ",22);
        ConfigServer.appendAppVersion(status,"0.6.7",0);
        if(status.length()!=1||!status.getBoolean("supportsInputSwitch"))throw new AssertionError("Incomplete metadata changed status");
        ConfigServer.appendAppVersion(status," 0.6.7 ",22);
        if(!"0.6.7".equals(status.get("appVersion"))||!Integer.valueOf(22).equals(status.get("appVersionCode"))
            ||!status.getBoolean("supportsInputSwitch"))throw new AssertionError("Unexpected version fields");
    }
}
