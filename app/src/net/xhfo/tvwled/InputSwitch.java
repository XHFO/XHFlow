package net.xhfo.tvwled;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import org.json.JSONObject;

final class InputSwitch {
    private static Intent player() {
        return new Intent("com.xiaomi.mitv.tvplayer.EXTSRC_PLAY")
            .setClassName("com.xiaomi.mitv.tvplayer","com.xiaomi.mitv.tvplayer.ExternalSourceActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static boolean available(Context context) {
        ResolveInfo info = context.getPackageManager().resolveActivity(player(),
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return info != null && info.activityInfo != null && info.activityInfo.exported
            && (info.activityInfo.permission == null || context.checkSelfPermission(info.activityInfo.permission)
                == android.content.pm.PackageManager.PERMISSION_GRANTED)
            && AmbientService.supportedSources().length > 0;
    }

    static int target(JSONObject body, DisplayEnvironment.Source[] inputs) throws HttpProtocol.Failure {
        Object id = body.opt("id");
        if (body.length() == 1 && ("23".equals(id) || "24".equals(id) || "29".equals(id) || "30".equals(id) || "34".equals(id))) {
            for (DisplayEnvironment.Source source : inputs)
                if (source.id.equals(id)) return Integer.parseInt(source.id);
        }
        throw new HttpProtocol.Failure(400,"请选择电视支持的输入");
    }

    static synchronized JSONObject dispatch(Context context, JSONObject body) throws Exception {
        int input = target(body, AmbientService.supportedSources());
        if (input != 34 && !available(context)) throw new HttpProtocol.Failure(503,"系统播放器不可用");
        try {
            if (input == 34) {
                if (!GuardService.goHome()) throw new HttpProtocol.Failure(503,"请启用 XH 光流后台守护后返回主页");
            } else {
                context.startActivity(player().putExtra("input",input));
            }
        } catch (RuntimeException denied) {
            throw new HttpProtocol.Failure(503,"电视系统未允许切换输入");
        }
        // Android may silently block background activity launches. Only status confirms a switch.
        return new JSONObject().put("accepted",true).put("id",Integer.toString(input));
    }
}
