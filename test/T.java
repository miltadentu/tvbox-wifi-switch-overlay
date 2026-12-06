import com.den.wifimenu.Parse;
import java.nio.file.*;
public class T {
  public static void main(String[] a) throws Exception {
    String o = new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8");
    for (Parse.Net n : Parse.scan(o)) System.out.println(n.ssid + "|" + n.rssi + "|" + n.freq + "|" + n.security);
    System.out.println(Parse.connectedSsid(o));
    String sys = "mConnectionEvents: startTime=12-06 10:41:42.316, SSID=\"Gaspar\", BSSID=a4:7c:c9:cb:43:24, durationMillis=1909, roamType=-1, connectionResult=1, level=-33, mChannelInfo=2417, x=1\nstartTime=12-05 09:00:00.000, SSID=\"Bob\", BSSID=a4:7c:c9:cb:43:25, durationMillis=10, connectionResult=2, mChannelInfo=2457\nstartTime=12-31 23:00:00.000, SSID=\"Old\", BSSID=a4:7c:c9:cb:43:26, durationMillis=10, connectionResult=1, mChannelInfo=5180";
    for (Parse.Ev e : Parse.sysEvents(sys, System.currentTimeMillis())) System.out.println(new java.util.Date(e.t) + " " + e.ssid + " " + e.freq + " ch" + Parse.channel(e.freq));
    System.out.println(Parse.redact("<string name=\"ConfigKey\">&quot;Gaspar&quot;WPA_PSK</string><string name=\"PreSharedKey\">&quot;secret123&quot;</string><string name=\"SSID\">&quot;Gaspar&quot;</string>"));
  }
}
