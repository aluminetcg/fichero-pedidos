package ar.fichero.pedidos;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String INICIO = "https://" + HOST + "/index.html";
    private static final int PEDIR_ARCHIVO = 1;
    private static final int PEDIR_GUARDAR = 2;
    private static final int PEDIR_AVISOS = 3;
    private static final String DESCARGAS = "https://github.com/aluminetcg/fichero-pedidos/releases/download/";
    private volatile boolean actualizando;

    private WebView web;
    private ValueCallback<Uri[]> esperaArchivo;
    private Uri fotoCamara;
    private Writer copia;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Puente(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest pedido) {
                Uri u = pedido.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String ruta = u.getPath();
                if (ruta == null || ruta.equals("/")) ruta = "/index.html";
                try {
                    InputStream in = getAssets().open(ruta.substring(1));
                    return new WebResourceResponse(tipo(ruta), "utf-8", in);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                            new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest pedido) {
                Uri u = pedido.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException e) {
                    // No hay ninguna app que abra ese enlace.
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> respuesta, FileChooserParams params) {
                if (esperaArchivo != null) esperaArchivo.onReceiveValue(null);
                esperaArchivo = respuesta;
                fotoCamara = null;

                boolean imagen = false;
                String[] tipos = params.getAcceptTypes();
                if (tipos != null) {
                    for (String t : tipos) {
                        if (t != null && t.startsWith("image")) imagen = true;
                    }
                }

                Intent elegir = new Intent(Intent.ACTION_GET_CONTENT);
                elegir.addCategory(Intent.CATEGORY_OPENABLE);
                elegir.setType(imagen ? "image/*" : "*/*");
                Intent selector = Intent.createChooser(elegir, imagen ? "Foto de la casa" : "Elegir archivo");

                if (imagen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        ContentValues datos = new ContentValues();
                        datos.put(MediaStore.Images.Media.DISPLAY_NAME, "casa-" + System.currentTimeMillis() + ".jpg");
                        datos.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                        fotoCamara = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, datos);
                        if (fotoCamara != null) {
                            Intent camara = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                            camara.putExtra(MediaStore.EXTRA_OUTPUT, fotoCamara);
                            camara.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            selector.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camara});
                        }
                    } catch (Exception e) {
                        fotoCamara = null;
                    }
                }

                try {
                    startActivityForResult(selector, PEDIR_ARCHIVO);
                } catch (ActivityNotFoundException e) {
                    descartarFotoCamara();
                    esperaArchivo = null;
                    return false;
                }
                return true;
            }
        });

        if (estado == null) web.loadUrl(INICIO);
        else web.restoreState(estado);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, PEDIR_AVISOS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int pedido, String[] permisos, int[] resultados) {
        super.onRequestPermissionsResult(pedido, permisos, resultados);
        if (pedido == PEDIR_AVISOS) avisarCambio();
    }

    @Override
    protected void onResume() {
        super.onResume();
        avisarCambio();
    }

    private void decirActualizacion(final String estado, final int dato) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                web.evaluateJavascript("window.actualizacion && window.actualizacion('" + estado + "'," + dato + ")", null);
            }
        });
    }

    /** Baja el APK nuevo desde las versiones publicadas del proyecto y se lo pasa al instalador de Android. */
    private void bajarEInstalar(String direccion) {
        File apk = new File(getCacheDir(), "actualizacion.apk");
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(direccion).openConnection();
            con.setConnectTimeout(20000);
            con.setReadTimeout(30000);
            con.setInstanceFollowRedirects(true);
            if (con.getResponseCode() != 200) throw new IOException("respuesta " + con.getResponseCode());
            long total = con.getContentLength();
            try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                byte[] buf = new byte[65536];
                long leido = 0;
                int n;
                int ultimo = -1;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    leido += n;
                    int pct = total > 0 ? (int) (leido * 100 / total) : 0;
                    if (pct != ultimo) {
                        ultimo = pct;
                        decirActualizacion("bajando", pct);
                    }
                }
            }
            decirActualizacion("instalando", 0);

            PackageInstaller instalador = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(getPackageName());
            int sesionId = instalador.createSession(params);
            try (PackageInstaller.Session sesion = instalador.openSession(sesionId)) {
                try (OutputStream out = sesion.openWrite("fichero", 0, apk.length());
                     InputStream in = new FileInputStream(apk)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    sesion.fsync(out);
                }
                Intent aviso = new Intent(this, InstalacionReceiver.class).setAction("ar.fichero.pedidos.INSTALAR");
                int banderas = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                sesion.commit(PendingIntent.getBroadcast(this, sesionId, aviso, banderas).getIntentSender());
            }
        } catch (Exception e) {
            decirActualizacion("error", 0);
        } finally {
            if (con != null) con.disconnect();
            apk.delete();
            actualizando = false;
        }
    }

    private void avisarCambio() {
        if (web != null) web.evaluateJavascript("window.avisosCambio && window.avisosCambio()", null);
    }

    private static String tipo(String ruta) {
        if (ruta.endsWith(".html")) return "text/html";
        if (ruta.endsWith(".js")) return "text/javascript";
        if (ruta.endsWith(".css")) return "text/css";
        if (ruta.endsWith(".json")) return "application/json";
        if (ruta.endsWith(".png")) return "image/png";
        if (ruta.endsWith(".jpg")) return "image/jpeg";
        if (ruta.endsWith(".svg")) return "image/svg+xml";
        if (ruta.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private void descartarFotoCamara() {
        if (fotoCamara != null) {
            try {
                getContentResolver().delete(fotoCamara, null, null);
            } catch (Exception e) {
                // Si no se puede borrar, queda una entrada vacía sin importancia.
            }
            fotoCamara = null;
        }
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent datos) {
        super.onActivityResult(pedido, resultado, datos);

        if (pedido == PEDIR_ARCHIVO) {
            ValueCallback<Uri[]> respuesta = esperaArchivo;
            esperaArchivo = null;
            if (respuesta == null) {
                descartarFotoCamara();
                return;
            }
            if (resultado != RESULT_OK) {
                descartarFotoCamara();
                respuesta.onReceiveValue(null);
                return;
            }
            if (datos != null && datos.getData() != null) {
                descartarFotoCamara();
                respuesta.onReceiveValue(new Uri[]{datos.getData()});
            } else if (fotoCamara != null) {
                Uri foto = fotoCamara;
                fotoCamara = null;
                respuesta.onReceiveValue(new Uri[]{foto});
            } else {
                respuesta.onReceiveValue(null);
            }
            return;
        }

        if (pedido == PEDIR_GUARDAR) {
            boolean ok = false;
            File temporal = new File(getCacheDir(), "copia.json");
            if (resultado == RESULT_OK && datos != null && datos.getData() != null) {
                try (InputStream in = new FileInputStream(temporal);
                     OutputStream out = getContentResolver().openOutputStream(datos.getData())) {
                    if (out != null) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        ok = true;
                    }
                } catch (IOException e) {
                    ok = false;
                }
            }
            temporal.delete();
            web.evaluateJavascript("window.copiaGuardada && window.copiaGuardada(" + ok + ")", null);
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(function(){try{return window.atras?window.atras():false}catch(e){return false}})()",
                new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String valor) {
                        if (!"true".equals(valor)) moveTaskToBack(true);
                    }
                });
    }

    @Override
    protected void onSaveInstanceState(Bundle estado) {
        super.onSaveInstanceState(estado);
        web.saveState(estado);
    }

    /** Lo que la página puede pedirle a la tablet: guardar el archivo de copia de seguridad. */
    private class Puente {
        @JavascriptInterface
        public synchronized void copiaInicio() {
            cerrarCopia();
            try {
                copia = new OutputStreamWriter(
                        new FileOutputStream(new File(getCacheDir(), "copia.json")), StandardCharsets.UTF_8);
            } catch (IOException e) {
                copia = null;
            }
        }

        @JavascriptInterface
        public synchronized void copiaTrozo(String texto) {
            if (copia == null) return;
            try {
                copia.write(texto);
            } catch (IOException e) {
                cerrarCopia();
            }
        }

        @JavascriptInterface
        public synchronized void copiaFin(final String nombre) {
            final boolean lista = copia != null;
            cerrarCopia();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!lista) {
                        web.evaluateJavascript("window.copiaGuardada && window.copiaGuardada(false)", null);
                        return;
                    }
                    Intent guardar = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    guardar.addCategory(Intent.CATEGORY_OPENABLE);
                    guardar.setType("application/json");
                    guardar.putExtra(Intent.EXTRA_TITLE, nombre == null ? "fichero-copia.json" : nombre);
                    try {
                        startActivityForResult(guardar, PEDIR_GUARDAR);
                    } catch (ActivityNotFoundException e) {
                        web.evaluateJavascript("window.copiaGuardada && window.copiaGuardada(false)", null);
                    }
                }
            });
        }

        @JavascriptInterface
        public String version() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (PackageManager.NameNotFoundException e) {
                return "";
            }
        }

        @JavascriptInterface
        public void actualizar(final String direccion) {
            if (direccion == null || !direccion.startsWith(DESCARGAS) || !direccion.endsWith(".apk")) {
                decirActualizacion("error", 0);
                return;
            }
            if (!getPackageManager().canRequestPackageInstalls()) {
                decirActualizacion("permiso", 0);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (ActivityNotFoundException e) {
                            // La tablet no tiene esa pantalla de ajustes.
                        }
                    }
                });
                return;
            }
            if (actualizando) return;
            actualizando = true;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    bajarEInstalar(direccion);
                }
            }).start();
        }

        @JavascriptInterface
        public void programarAvisos(String json) {
            Avisos.guardar(getApplicationContext(), json);
        }

        @JavascriptInterface
        public boolean avisosPermitidos() {
            return Avisos.permitidos(getApplicationContext());
        }

        @JavascriptInterface
        public void probarAviso() {
            Avisos.mostrar(getApplicationContext(), "prueba", "Aviso de prueba",
                    "Así te va a avisar el Fichero de Pedidos antes de cada entrega.");
        }

        @JavascriptInterface
        public void abrirPermisoAvisos() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Intent ajustes = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    ajustes.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                    try {
                        startActivity(ajustes);
                    } catch (ActivityNotFoundException e) {
                        // La tablet no tiene esa pantalla de ajustes.
                    }
                }
            });
        }

        private void cerrarCopia() {
            if (copia != null) {
                try {
                    copia.close();
                } catch (IOException e) {
                    // Nada que hacer.
                }
                copia = null;
            }
        }
    }
}
