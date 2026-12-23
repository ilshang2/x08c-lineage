import android.bluetooth.*;
import android.content.Context;
import android.os.Looper;
import java.lang.reflect.Method;
public class SinkConn {
    public static void main(String[] a) throws Exception {
        Looper.prepareMainLooper();
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        final Context ctx = (Context) at.getMethod("getSystemContext").invoke(thread);
        final BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        ad.getProfileProxy(ctx, new BluetoothProfile.ServiceListener() {
            public void onServiceConnected(int p, BluetoothProfile proxy) {
                try {
                    for (BluetoothDevice d : ad.getBondedDevices()) {
                        Method c = proxy.getClass().getMethod("connect", BluetoothDevice.class);
                        System.out.println("connect " + d.getName() + " -> " + c.invoke(proxy, d));
                    }
                    for (int i = 0; i < 15; i++) {
                        Thread.sleep(1000);
                        for (BluetoothDevice d : ad.getBondedDevices())
                            System.out.println(i + "s " + d.getName() + " state=" + proxy.getConnectionState(d));
                    }
                } catch (Exception e) { e.printStackTrace(); }
                System.exit(0);
            }
            public void onServiceDisconnected(int p) {}
        }, 11);
        Looper.loop();
    }
}
