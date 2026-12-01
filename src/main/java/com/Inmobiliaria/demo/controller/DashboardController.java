package com.Inmobiliaria.demo.controller;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.Inmobiliaria.demo.dto.IngresoDiarioDTO;
import com.Inmobiliaria.demo.dto.IngresoMensualDTO;
import com.Inmobiliaria.demo.service.DashboardService;
import com.Inmobiliaria.demo.service.LoteService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final LoteService loteService;
    private final DashboardService dashboardService;

    // ─────────────────────────────────────────────────────────────────────────
    // ENDPOINT 1 — Totales generales (tarjetas y gráficos del dashboard)
    // GET /api/dashboard/totales
    // ─────────────────────────────────────────────────────────────────────────
    @GetMapping("/totales")
    public Map<String, Object> obtenerTotales() {
        Map<String, Object> respuesta = new HashMap<>(dashboardService.contarEntidades());

        // Gráfico de Lotes (Disponible, Vendido, Separado)
        List<Object[]> resultadosLotes = loteService.obtenerConteoPorEstadoYPrograma();
        respuesta.put("graficoLotes", procesarResultadosParaGrafico(resultadosLotes));

        // Gráfico de Contratos (CONTADO vs FINANCIADO)
        List<Object[]> resultadosContratos = dashboardService.contarContratosPorProgramaYTipo();
        respuesta.put("graficoContratos", procesarResultadosParaGrafico(resultadosContratos));

        return respuesta;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ENDPOINT 2 — Ingresos diarios consolidados
    // GET /api/dashboard/ingresos-diarios
    // GET /api/dashboard/ingresos-diarios?fecha=2026-05-19
    // ─────────────────────────────────────────────────────────────────────────
    @GetMapping("/ingresos-diarios")
    public IngresoDiarioDTO obtenerIngresosDiarios(
            @RequestParam(value = "fecha", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate fecha) {

        LocalDate diaConsulta = (fecha != null) ? fecha : LocalDate.now();
        return dashboardService.obtenerIngresosDiarios(diaConsulta);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // ENDPOINT 3 — Ingresos mensuales (hasta 12 meses)
    // GET /api/dashboard/ingresos-por-mes
    // GET /api/dashboard/ingresos-por-mes?desde=2026-05-01&hasta=2026-07-01
    // ─────────────────────────────────────────────────────────────────────────
    @GetMapping("/ingresos-por-mes")
    public List<IngresoMensualDTO> obtenerIngresosPorMes(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate desde,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate hasta) {

        if (hasta == null) hasta = LocalDate.now();
        if (desde == null) desde = hasta.minusMonths(11);

        // Limitar a máximo 12 meses
        LocalDate limite = hasta.minusMonths(11);
        if (desde.isBefore(limite)) desde = limite;

        return dashboardService.getIngresosPorMes(desde, hasta);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Método auxiliar genérico
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Convierte una lista de Object[] en Map<Nombre, Map<Categoria, Cantidad>>
     * que requiere el Frontend para los gráficos de barras.
     */
    private Map<String, Map<String, Long>> procesarResultadosParaGrafico(List<Object[]> resultados) {
        Map<String, Map<String, Long>> mapaFinal = new HashMap<>();

        if (resultados != null) {
            for (Object[] fila : resultados) {
                String nombrePrograma = (String) fila[0];
                String categoria      = fila[1].toString();
                Long   cantidad       = ((Number) fila[2]).longValue();

                mapaFinal.putIfAbsent(nombrePrograma, new HashMap<>());
                mapaFinal.get(nombrePrograma).put(categoria, cantidad);
            }
        }
        return mapaFinal;
    }
}
