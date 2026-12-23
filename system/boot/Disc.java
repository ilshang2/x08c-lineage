import android.bluetooth.BluetoothAdapter;
import java.lang.reflect.Method;
public class Disc {
    public static void main(String[] args) throws Exception {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        for (int i = 0; i < 90 && ad.getState() != BluetoothAdapter.STATE_ON; i++) Thread.sleep(1000);
        int mode = BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE;
        for (Method m : BluetoothAdapter.class.getDeclaredMethods()) {
            if (!m.getName().equals("setScanMode") && !m.getName().equals("setDiscoverableTimeout")) continue;
            m.setAccessible(true);
            Class<?>[] p = m.getParameterTypes();
            Object r = null;
            try {
                if (m.getName().equals("setDiscoverableTimeout") && p.length == 1) r = m.invoke(ad, p[0] == long.class ? (Object) 0L : (Object) 0);
                else if (p.length == 2) r = m.invoke(ad, mode, p[1] == long.class ? (Object) 0L : (Object) 0);
                else if (p.length == 1) r = m.invoke(ad, mode);
            } catch (Exception e) { r = e.getCause(); }
            System.out.println(m + " -> " + r);
        }
        System.out.println("scanMode=" + ad.getScanMode());
    }
}
