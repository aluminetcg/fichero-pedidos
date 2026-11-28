package ar.fichero.pedidos;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** Recibe el resultado de instalar una actualización y abre la pantalla de confirmación de Android. */
public class InstalacionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        int estado = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (estado == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmar = in.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmar != null) {
                confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    c.startActivity(confirmar);
                } catch (RuntimeException e) {
                    Toast.makeText(c, "No se pudo abrir el instalador.", Toast.LENGTH_LONG).show();
                }
            }
        } else if (estado != PackageInstaller.STATUS_SUCCESS) {
            String motivo = in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Toast.makeText(c, "La actualización no se instaló" + (motivo == null ? "." : ": " + motivo),
                    Toast.LENGTH_LONG).show();
        }
    }
}
