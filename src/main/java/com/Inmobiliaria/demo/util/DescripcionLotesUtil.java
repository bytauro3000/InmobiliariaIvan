package com.Inmobiliaria.demo.util;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.Inmobiliaria.demo.entity.Contrato;
import com.Inmobiliaria.demo.entity.ContratoLote;
import com.Inmobiliaria.demo.entity.Lote;

/**
 * Construye descripciones legibles de TODOS los lotes de un contrato.
 * Antes se usaba solo el primer lote y las boletas/recibos de contratos
 * con dos lotes mostraban uno solo.
 */
public final class DescripcionLotesUtil {

    private DescripcionLotesUtil() {
    }

    private static final Comparator<Lote> ORDEN_LOTE =
            Comparator.comparing((Lote l) -> l.getManzana() != null ? l.getManzana() : "",
                            DescripcionLotesUtil::compararNatural)
                    .thenComparing(l -> l.getNumeroLote() != null ? l.getNumeroLote() : "",
                            DescripcionLotesUtil::compararNatural);

    /** Ej: "Mz. A Lt. 04 y Mz. A Lt. 05" */
    public static String describirLotes(Contrato contrato) {
        if (contrato == null || contrato.getLotes() == null || contrato.getLotes().isEmpty()) {
            return "";
        }

        List<String> partes = contrato.getLotes().stream()
                .map(ContratoLote::getLote)
                .filter(Objects::nonNull)
                .distinct()
                .sorted(ORDEN_LOTE)
                .map(DescripcionLotesUtil::formatearLote)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toList());

        return unirNatural(partes);
    }

    /** Ej: "PROGRAMA DE VIVIENDA NAPOLE" o "PROGRAMA A / PROGRAMA B" */
    public static String describirProgramas(Contrato contrato) {
        if (contrato == null || contrato.getLotes() == null || contrato.getLotes().isEmpty()) {
            return "";
        }

        Set<String> programas = new LinkedHashSet<>();
        for (ContratoLote cl : contrato.getLotes()) {
            Lote lote = cl != null ? cl.getLote() : null;
            if (lote != null && lote.getPrograma() != null
                    && lote.getPrograma().getNombrePrograma() != null) {
                String nombre = lote.getPrograma().getNombrePrograma().trim();
                if (!nombre.isEmpty()) {
                    programas.add(nombre);
                }
            }
        }
        return String.join(" / ", programas);
    }

    /** Formato VMA para la boleta: "Pago de letra Mz. A Lt. 04 - Proyecto: Programa de Vivienda Los Aries" */
    public static String descripcionBoletaVma(Contrato contrato) {
        String lotes = describirLotes(contrato);
        String sufijo = sufijoProyectoVma(describirProgramas(contrato));
        if (lotes.isBlank()) {
            return "Pago de letra" + sufijo;
        }
        return "Pago de letra " + lotes + sufijo;
    }

    /** Formato VMA para boleta de varias letras: "Pago de 3 letras de la Mz. ... - Proyecto: X" */
    public static String descripcionCombinadaVma(Contrato contrato, int cantidadLetras) {
        String lotes = describirLotes(contrato);
        String sufijo = sufijoProyectoVma(describirProgramas(contrato));
        if (lotes.isBlank()) {
            return "Pago de " + cantidadLetras + " letras" + sufijo;
        }
        return "Pago de " + cantidadLetras + " letras de la " + lotes + sufijo;
    }

    /** Formato VMA para boleta de mora: "Pago de mora Mz. A Lt. 04 - Proyecto: X" */
    public static String descripcionMoraVma(Contrato contrato) {
        String lotes = describirLotes(contrato);
        String sufijo = sufijoProyectoVma(describirProgramas(contrato));
        if (lotes.isBlank()) {
            return "Pago de mora" + sufijo;
        }
        return "Pago de mora " + lotes + sufijo;
    }

    /** Formato VMA para boleta de mora de varias letras: "Pago de mora de 3 letras de la Mz. ... - Proyecto: X" */
    public static String descripcionCombinadaMoraVma(Contrato contrato, int cantidadLetras) {
        String lotes = describirLotes(contrato);
        String sufijo = sufijoProyectoVma(describirProgramas(contrato));
        if (lotes.isBlank()) {
            return "Pago de mora de " + cantidadLetras + " letras" + sufijo;
        }
        return "Pago de mora de " + cantidadLetras + " letras de la " + lotes + sufijo;
    }

    /** Formato Merruic para la boleta: "Pago de letra Mz. A Lt. 04 y Mz. A Lt. 05 del Programa: X" */
    public static String descripcionBoletaMerruic(Contrato contrato) {
        String lotes = describirLotes(contrato);
        if (lotes.isBlank()) {
            return "Pago de letra";
        }
        return "Pago de letra " + lotes + sufijoPrograma(describirProgramas(contrato));
    }

    /** Formato para observaciones/reporte: "Pago de letra N° 13 de la Mz. A Lt. 04 y Mz. A Lt. 05 del Programa: X" */
    public static String descripcionObservacion(Contrato contrato, String numeroLetra) {
        String numero = limpiarNumeroLetra(numeroLetra);
        String lotes = describirLotes(contrato);
        StringBuilder sb = new StringBuilder("Pago de letra");
        if (!numero.isBlank()) {
            sb.append(" N° ").append(numero);
        }
        if (!lotes.isBlank()) {
            sb.append(" de la ").append(lotes);
        }
        sb.append(sufijoPrograma(describirProgramas(contrato)));
        return sb.toString();
    }

    /** Formato Ivan para la boleta: "LETRA 13 POR LA COMPRA DE LOTE(S)... - Mz. A Lt. 04 y Mz. A Lt. 05" */
    public static String descripcionBoletaIvan(Contrato contrato, String numeroLetra) {
        return descripcionIvanConLetras(contrato, "LETRA " + limpiarNumeroLetra(numeroLetra));
    }

    /** Variante para varias letras (el texto ya incluye "LETRA 75, 76 Y 77"). */
    public static String descripcionIvanConLetras(Contrato contrato, String letrasStr) {
        String programas = describirProgramas(contrato);
        String lotes = describirLotes(contrato);

        StringBuilder sb = new StringBuilder(letrasStr)
                .append(" POR LA COMPRA DE LOTE(S) DE TERRENO RUSTICO PROGRAMA DE VIV. ")
                .append(programas.toUpperCase());
        if (!lotes.isBlank()) {
            sb.append(" - ").append(lotes);
        }
        return sb.toString();
    }

    /** Formato Merruic para boleta de varias letras: "Pago de 3 letras de la Mz. ... del Programa: X" */
    public static String descripcionCombinadaMerruic(Contrato contrato, int cantidadLetras) {
        return "Pago de " + cantidadLetras + " letras de la " + describirLotes(contrato)
                + sufijoPrograma(describirProgramas(contrato));
    }

    /** Formato Merruic para boleta de mora: "Pago de mora de 3 letras de la Mz. ... del Programa: X" */
    public static String descripcionCombinadaMoraMerruic(Contrato contrato, int cantidadLetras) {
        return "Pago de mora de " + cantidadLetras + " letras de la " + describirLotes(contrato)
                + sufijoPrograma(describirProgramas(contrato));
    }

    public static String formatearLote(Lote lote) {
        if (lote == null) {
            return "";
        }
        String mz = lote.getManzana() != null ? lote.getManzana().trim() : "";
        String lt = lote.getNumeroLote() != null ? lote.getNumeroLote().trim() : "";
        if (mz.isBlank() && lt.isBlank()) {
            return "";
        }
        return "Mz. " + mz + " Lt. " + lt;
    }

    public static String limpiarNumeroLetra(String numeroLetra) {
        if (numeroLetra == null) {
            return "";
        }
        int idx = numeroLetra.indexOf('/');
        return (idx >= 0 ? numeroLetra.substring(0, idx) : numeroLetra).trim();
    }

    private static String sufijoPrograma(String programas) {
        return programas == null || programas.isBlank()
                ? ""
                : " del Programa: " + programas.toUpperCase();
    }

    private static String sufijoProyectoVma(String programas) {
        return programas == null || programas.isBlank()
                ? ""
                : " - Proyecto: " + programas;
    }

    private static String unirNatural(List<String> partes) {
        if (partes == null || partes.isEmpty()) {
            return "";
        }
        if (partes.size() == 1) {
            return partes.get(0);
        }
        if (partes.size() == 2) {
            return partes.get(0) + " y " + partes.get(1);
        }
        return String.join(", ", partes.subList(0, partes.size() - 1))
                + " y " + partes.get(partes.size() - 1);
    }

    private static int compararNatural(String a, String b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;

        String at = a.trim();
        String bt = b.trim();
        try {
            int na = Integer.parseInt(at);
            try {
                return Integer.compare(na, Integer.parseInt(bt));
            } catch (NumberFormatException e) {
                return -1;
            }
        } catch (NumberFormatException e) {
            try {
                Integer.parseInt(bt);
                return 1;
            } catch (NumberFormatException e2) {
                return at.compareToIgnoreCase(bt);
            }
        }
    }
}
