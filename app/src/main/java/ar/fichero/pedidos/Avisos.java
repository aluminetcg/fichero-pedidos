package ar.fichero.pedidos;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Avisos de entregas: la página manda la lista y acá se programan en la tablet. */
final class Avisos {

    static final String ACCION = "ar.fichero.pedidos.AVISO";
    private static final String PREFS = "avisos";
    private static final String LISTA = "lista";
    private static final String CUENTA = "cuenta";
    private static final String CANAL = "entregas";
    private static final int MAXIMO = 60;

    private Avisos() {
    }

    static void guardar(Context c, String json) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LISTA, json == null ? "[]" : json).apply();
        programar(c);
    }

    static void programar(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AlarmManager alarmas = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (alarmas == null) return;

        int antes = p.getInt(CUENTA, 0);
        for (int i = 0; i < antes; i++) {
            Intent viejo = new Intent(c, AvisoReceiver.class).setAction(ACCION);
            PendingIntent pi = PendingIntent.getBroadcast(c, i, viejo,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pi != null) {
                alarmas.cancel(pi);
                pi.cancel();
            }
        }

        int n = 0;
        long ahora = System.currentTimeMillis();
        try {
            JSONArray lista = new JSONArray(p.getString(LISTA, "[]"));
            for (int i = 0; i < lista.length() && n < MAXIMO; i++) {
                JSONObject o = lista.getJSONObject(i);
                long cuando = o.getLong("cuando");
                if (cuando <= ahora) continue;
                Intent in = new Intent(c, AvisoReceiver.class).setAction(ACCION);
                in.putExtra("id", o.optString("id", "aviso"));
                in.putExtra("titulo", o.optString("titulo", "Entrega"));
                in.putExtra("texto", o.optString("texto", ""));
                PendingIntent pi = PendingIntent.getBroadcast(c, n, in,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                alarmas.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, pi);
                n++;
            }
        } catch (JSONException e) {
            // Lista ilegible: no se programa nada más.
        }
        p.edit().putInt(CUENTA, n).apply();
    }

    static boolean permitidos(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.areNotificationsEnabled();
    }

    static void mostrar(Context c, String id, String titulo, String texto) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            NotificationChannel canal = new NotificationChannel(CANAL, "Avisos de entregas",
                    NotificationManager.IMPORTANCE_HIGH);
            canal.setDescription("Recordatorios de las próximas entregas");
            nm.createNotificationChannel(canal);

            Intent abrir = new Intent(c, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent alTocar = PendingIntent.getActivity(c, 0, abrir,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder b = new Notification.Builder(c, CANAL)
                    .setSmallIcon(R.drawable.ic_aviso)
                    .setColor(0xFFB3204F)
                    .setContentTitle(titulo)
                    .setContentText(texto)
                    .setStyle(new Notification.BigTextStyle().bigText(texto))
                    .setAutoCancel(true)
                    .setContentIntent(alTocar);
            nm.notify(id == null ? 0 : id.hashCode(), b.build());
        } catch (RuntimeException e) {
            // Sin permiso de avisos u otro problema del sistema: no se muestra.
        }
    }
}
