import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
public class Unbond {
    public static void main(String[] a) throws Exception {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        for (BluetoothDevice d : ad.getBondedDevices()) {
            Object r = BluetoothDevice.class.getMethod("removeBond").invoke(d);
            System.out.println("removeBond " + d.getName() + " -> " + r);
        }
    }
}
