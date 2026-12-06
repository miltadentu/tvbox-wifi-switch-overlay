import com.den.wifimenu.Parse;
import java.nio.file.*;
public class T {
  public static void main(String[] a) throws Exception {
    String o = new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8");
    for (Parse.Net n : Parse.scan(o + "\n  aa:bb:cc:dd:ee:ff   5180  -50(0:-52/1:-53)   3.1   R 94 net   [WPA3-SAE-CCMP][ESS]\n  aa:bb:cc:dd:ee:f0   5180  -90   3.1        [ESS]"))
      System.out.println(n.ssid + "|" + n.rssi + "|" + n.freq + "|" + n.security);
    System.out.println(Parse.connectedSsid(o));
    System.out.println(Parse.first(o, "inet (\\S+)") + " " + Parse.first(o, "^\\d*\\s*default via (\\S+) dev wlan0") + " " + Parse.first(o,"RSSI: (-?\\d+)")+" "+Parse.first(o,"Link speed: (\\d+)"));
    System.out.println(Parse.quote("a'b c"));
  }
}
