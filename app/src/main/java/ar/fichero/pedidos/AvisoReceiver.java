package ar.fichero.pedidos;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Recibe la alarma de cada aviso y vuelve a programarlos cuando la tablet se reinicia o la app se actualiza. */
public class AvisoReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        String accion = in == null ? null : in.getAction();
        if (Avisos.ACCION.equals(accion)) {
            Avisos.mostrar(c, in.getStringExtra("id"), in.getStringExtra("titulo"), in.getStringExtra("texto"));
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(accion) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(accion)) {
            Avisos.programar(c);
        }
    }
}
