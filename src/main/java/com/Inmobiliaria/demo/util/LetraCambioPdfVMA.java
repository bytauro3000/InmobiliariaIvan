package com.Inmobiliaria.demo.util;

import com.Inmobiliaria.demo.dto.ReporteLetraCambioDTO;
import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.io.util.StreamUtil;
import com.itextpdf.kernel.geom.PageSize;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfViewerPreferences;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.pdf.canvas.PdfCanvas;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

public class LetraCambioPdfVMA {

    // ── Dimensiones de página (igual que el frontend: format:[216,110]) ────────
    private static final float PAGE_WIDTH_MM  = 216f;
    private static final float PAGE_HEIGHT_MM = 110f;

    // ── Factor de conversión mm → pt (1 mm = 2.8346 pt) ──────────────────────
    private static final float MM_TO_PT = 2.8346f;

    // ── Tamaño de fuente (igual que el frontend: doc.setFontSize(10)) ─────────
    private static final float FONT_SIZE = 10f;

    // ── Desplazamiento global del contenido en el eje Y ────────────────────────
    // Ajuste de alineación de impresión: desplaza el contenido completo 3pt
    // según la calibración deseada sobre la letra física.
    // Unidad: puntos PDF (1 pt = 1/72 in ≈ 0.353 mm).
    private static final float CONTENT_Y_SHIFT_PT = 3f;

    // ── Ajustes de posicion VMA (expresados en puntos PDF) ───────────────────
    private static final float PT_TO_MM = 25.4f / 72f;
    private static final float X_SHIFT_MM = 10f * PT_TO_MM;
    private static final float ROW1_DY_MM = -2f * PT_TO_MM;
    private static final float ROW2_DY_MM = 3f * PT_TO_MM;
    private static final float ROW3_DY_MM = 3f * PT_TO_MM;
    private static final float NUMERO_LETRA_DX_MM = -5f;
    private static final float ROW1_DX_ADJ_MM = 10f;
    private static final float ROW2_DY_ADJ_MM = 5f;
    private static final float ROW1_DX_FINAL_MM = 9f;
    private static final float ROW1_FECHAS_Y_MM = 20f;
    private static final float ROW1_DISTRITO_DX_MM = 2f;
    private static final float ROW1_FECHA_GIRO_DX_MM = 0f;
    private static final float ROW1_FECHA_VENC_DX_MM = 2f;
    private static final float ROW1_IMPORTE_DX_MM = -2f;
    private static final float POST_ROW1_DX_MM = 3f;
    private static final float POST_ROW1_DY_MM = -2f;
    private static final float POST_ROW1_STEP2_DX_MM = -1f;
    private static final float POST_ROW1_STEP2_DY_MM = 1f;

    // ── Formateador de fechas: LocalDate → "dd/MM/yyyy" ───────────────────────
    // Igual que el frontend: `${dia}/${mes}/${anio}`
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // ── Rutas de fuentes en el classpath (idénticas a ComprobantePagoLetraPdf) ─
    private static final String FONT_COURIER_BOLD = "fonts/COURBD.TTF";
    private static final String FONT_COURIER_REGULAR = "fonts/COUR.TTF";

    // ────────────────────────────────────────────────────────────────────────────
    // MÉTODO PRINCIPAL
    // ────────────────────────────────────────────────────────────────────────────

    public static byte[] generar(List<ReporteLetraCambioDTO> reportes, String moneda) {

        // Ordenar ascendente por número de letra (ej: "1/60", "2/60", ...)
        // Igual que el frontend:
        //   reportes.sort((a,b) => parseInt(a.numeroLetra) - parseInt(b.numeroLetra))
        reportes.sort((a, b) -> {
            int numA = Integer.parseInt(a.getNumeroLetra().split("/")[0]);
            int numB = Integer.parseInt(b.getNumeroLetra().split("/")[0]);
            return Integer.compare(numA, numB);
        });

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        try {
            PdfWriter   writer = new PdfWriter(out);
            PdfDocument pdf    = new PdfDocument(writer);

            // ── FIX ANTI-DESALINEACIÓN ────────────────────────────────────────
            // PrintScaling = NONE previene que el visor escale el PDF al imprimir.
            // El usuario verá "Ajustar página" desmarcado en el diálogo de impresión.
            // Esto elimina el desplazamiento en X e Y sobre la letra física.
            PdfViewerPreferences prefs = new PdfViewerPreferences();
            prefs.setPrintScaling(PdfViewerPreferences.PdfViewerPreferencesConstants.NONE);
            pdf.getCatalog().setViewerPreferences(prefs);

            // Tamaño de página personalizado en puntos
            PageSize pageSize = new PageSize(
                    toPoints(PAGE_WIDTH_MM),
                    toPoints(PAGE_HEIGHT_MM)
            );

            // ── FUENTES COURIER EMBEBIDAS ─────────────────────────────────────
            // Mismas fuentes que usan los recibos (ComprobantePagoLetraPdf).
            // PdfEncodings.WINANSI garantiza correcta representación de caracteres
            // latinos (ñ, tildes, etc.) en todos los sistemas operativos.
            PdfFont fontBold = cargarFuente(FONT_COURIER_BOLD);
            PdfFont fontRegular = cargarFuente(FONT_COURIER_REGULAR);

            // ── SÍMBOLO DE MONEDA ─────────────────────────────────────────────
            // El frontend usa el template literal:
            //   `${moneda === 'PEN' ? 'S/ ' : '$ '} ${importeFormateado}`
            //    → "S/ " + " " + importe = "S/  1,234.56"  (2 espacios)
            //    → "$ "  + " " + importe = "$  1,234.56"   (2 espacios)
            // Se replica aquí para igualar la posición visual del importe.
            String simboloMoneda = "PEN".equals(moneda) ? "S/. " : "$ ";

            for (ReporteLetraCambioDTO reporte : reportes) {
                PdfPage   page   = pdf.addNewPage(pageSize);
                PdfCanvas canvas = new PdfCanvas(page);

                // ── FILA 1 ────────────────────────────────────────────────────

                // FILA 1: subir 2 pt y desplazar 10 pt a la derecha
                // Número de letra
                escribir(canvas, fontBold, FONT_SIZE,
                        reporte.getNumeroLetra(),
                        52 + ROW1_DX_FINAL_MM, 18);

                // Distrito / lugar de giro (posicion intercambiada con Fecha de Giro para VMA)
                escribir(canvas, fontBold, FONT_SIZE,
                        reporte.getDistritoNombre(),
                        98 + ROW1_DX_FINAL_MM + ROW1_DISTRITO_DX_MM, 18);

                // Fecha de Giro (posicion intercambiada con Distrito para VMA)
                escribir(canvas, fontBold, FONT_SIZE,
                        formatearFecha(reporte.getFechaGiro()),
                        128 + ROW1_DX_FINAL_MM + ROW1_FECHA_GIRO_DX_MM, ROW1_FECHAS_Y_MM);

                // Fecha de Vencimiento
                escribir(canvas, fontBold, FONT_SIZE,
                        formatearFecha(reporte.getFechaVencimiento()),
                        152 + ROW1_DX_FINAL_MM + ROW1_FECHA_VENC_DX_MM, ROW1_FECHAS_Y_MM);

                // Importe
                escribir(canvas, fontBold, FONT_SIZE,
                        simboloMoneda + formatearImporte(reporte.getImporte()),
                        183 + ROW1_DX_FINAL_MM + ROW1_IMPORTE_DX_MM, 18);

                // ── FILA 2 ────────────────────────────────────────────────────
                // Importe en letras
                escribir(canvas, fontBold, FONT_SIZE,
                        reporte.getImporteLetras(),
                        53 + POST_ROW1_DX_MM + POST_ROW1_STEP2_DX_MM,
                        40 + POST_ROW1_DY_MM + POST_ROW1_STEP2_DY_MM);

                // ── FILA 3 ────────────────────────────────────────────────────
                // Cliente 1 (nombre + apellidos)
                if (reporte.getCliente1Nombre() != null) {
                    String cliente1 = reporte.getCliente1Nombre();
                    if (reporte.getCliente1Apellidos() != null
                            && !reporte.getCliente1Apellidos().isBlank()) {
                        cliente1 += " " + reporte.getCliente1Apellidos();
                    }
                    escribir(canvas, fontBold, FONT_SIZE, cliente1,
                            64 + POST_ROW1_DX_MM + POST_ROW1_STEP2_DX_MM,
                            51 + POST_ROW1_DY_MM + POST_ROW1_STEP2_DY_MM);
                }

                // ── FILA 4 ────────────────────────────────────────────────────
                // Cliente 2 y su DNI/RUC separados 3 mm
                if (reporte.getCliente2Nombre() != null
                        && !reporte.getCliente2Nombre().isBlank()) {
                    String cliente2 = reporte.getCliente2Nombre();
                    if (reporte.getCliente2Apellidos() != null
                            && !reporte.getCliente2Apellidos().isBlank()) {
                        cliente2 += " " + reporte.getCliente2Apellidos();
                    }
                    escribir(canvas, fontBold, FONT_SIZE, cliente2,
                            54 + POST_ROW1_DX_MM + POST_ROW1_STEP2_DX_MM,
                            56 + POST_ROW1_DY_MM + POST_ROW1_STEP2_DY_MM);

                    String dni2 = "DNI/RUC:" + reporte.getCliente2NumDocumento();
                    float anchoCliente2Mm = fontBold.getWidth(cliente2, FONT_SIZE) * PT_TO_MM;
                    escribir(canvas, fontBold, FONT_SIZE, dni2,
                            54 + POST_ROW1_DX_MM + POST_ROW1_STEP2_DX_MM + anchoCliente2Mm + 3f,
                            56 + POST_ROW1_DY_MM + POST_ROW1_STEP2_DY_MM);
                }

                // ── FILA 5 ────────────────────────────────────────────────────
                // Dirección cliente 1 y Distrito cliente 1 (1 mm después de la dirección)
                float dirX = 64 + POST_ROW1_DX_MM + POST_ROW1_STEP2_DX_MM;
                float dirY = 61 + POST_ROW1_DY_MM + POST_ROW1_STEP2_DY_MM;
                float dirWidthMm = 0f;
                if (reporte.getCliente1Direccion() != null) {
                    escribir(canvas, fontRegular, FONT_SIZE - 3f,
                            reporte.getCliente1Direccion(),
                            dirX, dirY);
                    dirWidthMm = fontRegular.getWidth(
                            reporte.getCliente1Direccion(), FONT_SIZE - 3f) * PT_TO_MM;
                }
                escribir(canvas, fontRegular, FONT_SIZE - 1f,
                        "distrito:" + reporte.getCliente1Distrito(),
                        dirX + dirWidthMm + 1f, dirY);

                // ── FILA 6 ────────────────────────────────────────────────────
                // DNI cliente 1 (posicion absoluta)
                escribir(canvas, fontBold, FONT_SIZE,
                        reporte.getCliente1NumDocumento(),
                        61, 64);

                canvas.release();
            }

            pdf.close();

        } catch (IOException e) {
            throw new RuntimeException("Error al generar el PDF de letras de cambio", e);
        }

        return out.toByteArray();
    }

    // ── MÉTODOS AUXILIARES ────────────────────────────────────────────────────

    private static void escribir(PdfCanvas canvas, PdfFont font, float fontSize,
                                 String texto, float xMm, float yMm) {
        if (texto == null || texto.isBlank()) return;

        float xPt = toPoints(xMm);
        float yPt = toPoints(PAGE_HEIGHT_MM - yMm) - CONTENT_Y_SHIFT_PT;

        canvas.beginText()
              .setFontAndSize(font, fontSize)
              .moveText(xPt, yPt)
              .showText(texto)
              .endText();
    }

    /** Convierte milímetros a puntos PDF (1 mm = 2.8346 pt) */
    private static float toPoints(float mm) {
        return mm * MM_TO_PT;
    }

    /**
     * Formatea LocalDate a "dd/MM/yyyy".
     * Igual que el frontend: `${dia}/${mes}/${anio}`
     */
    private static String formatearFecha(LocalDate fecha) {
        if (fecha == null) return "";
        return fecha.format(DATE_FMT);
    }

    
    private static String formatearImporte(BigDecimal importe) {
        if (importe == null) return "0.00";
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        DecimalFormat df = new DecimalFormat("#,##0.00", symbols);
        return df.format(importe);
    }

  
    private static PdfFont cargarFuente(String path) throws IOException {
        try {
            InputStream is = LetraCambioPdfVMA.class.getClassLoader().getResourceAsStream(path);
            if (is == null) {
                throw new IOException("Fuente no encontrada en el classpath: " + path
                        + " — verifica que el archivo exista en src/main/resources/fonts/");
            }
            byte[] bytes = StreamUtil.inputStreamToArray(is);
            return PdfFontFactory.createFont(bytes, PdfEncodings.WINANSI);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Error al cargar la fuente '" + path + "': " + e.getMessage(), e);
        }
    }
}
