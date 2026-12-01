package com.Inmobiliaria.demo.service.impl;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.Inmobiliaria.demo.client.InscripcionClient;
import com.Inmobiliaria.demo.dto.IngresoDiarioDTO;
import com.Inmobiliaria.demo.dto.IngresoMensualDTO;
import com.Inmobiliaria.demo.repository.ContratoRepository;
import com.Inmobiliaria.demo.repository.PagoInicialRepository;
import com.Inmobiliaria.demo.repository.PagoLetraRepository;
import com.Inmobiliaria.demo.repository.PagoMoraRepository;
import com.Inmobiliaria.demo.service.DashboardService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements DashboardService {

    private final ContratoRepository contratoRepository;
    private final PagoLetraRepository pagoLetraRepository;
    private final PagoMoraRepository pagoMoraRepository;
    private final PagoInicialRepository pagoInicialRepository;
    private final InscripcionClient inscripcionClient;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public Map<String, Long> contarEntidades() {
        Map<String, Long> conteos = jdbcTemplate.queryForObject(
                "SELECT " +
                "(SELECT COUNT(*) FROM vendedor) AS vendedores, " +
                "(SELECT COUNT(*) FROM parcelero) AS parceleros, " +
                "(SELECT COUNT(*) FROM programa) AS programas, " +
                "(SELECT COUNT(*) FROM lote) AS lotes, " +
                "(SELECT COUNT(*) FROM cliente) AS clientes",
                (rs, rowNum) -> {
                    Map<String, Long> fila = new HashMap<>();
                    fila.put("vendedores", rs.getLong("vendedores"));
                    fila.put("parceleros", rs.getLong("parceleros"));
                    fila.put("programas", rs.getLong("programas"));
                    fila.put("lotes", rs.getLong("lotes"));
                    fila.put("clientes", rs.getLong("clientes"));
                    return fila;
                });
        return conteos != null ? conteos : new HashMap<>();
    }

    @Override
    @Cacheable(value = "dashboardTotales", key = "'contratos_por_programa_tipo'")
    public List<Object[]> contarContratosPorProgramaYTipo() {
        return contratoRepository.contarContratosPorProgramaYTipo();
    }

    @Override
    public IngresoDiarioDTO obtenerIngresosDiarios(LocalDate fecha) {
        LocalDateTime desde = fecha.atStartOfDay();
        LocalDateTime hasta = fecha.plusDays(1).atStartOfDay();

        BigDecimal totalLetras = pagoLetraRepository.sumImportePagadoByFechaRango(desde, hasta);
        long cantidadLetras = pagoLetraRepository.countByFechaRango(desde, hasta);

        BigDecimal totalMoras = pagoMoraRepository.sumImportePagadoByFechaRango(desde, hasta);
        long cantidadMoras = pagoMoraRepository.countByFechaRango(desde, hasta);

        BigDecimal totalIniciales = pagoInicialRepository.sumImportePagadoByFechaRango(desde, hasta);
        long cantidadIniciales = pagoInicialRepository.countByFechaRango(desde, hasta);

        BigDecimal totalInscripciones = BigDecimal.ZERO;
        long cantidadInscripciones = 0L;

        try {
            Map<String, Object> respuestaMicroservicio =
                    inscripcionClient.obtenerIngresosDiarios(fecha.toString());

            if (respuestaMicroservicio != null) {
                Object montoObj = respuestaMicroservicio.get("totalMonto");
                Object cantidadObj = respuestaMicroservicio.get("cantidad");

                if (montoObj != null) {
                    totalInscripciones = new BigDecimal(montoObj.toString());
                }
                if (cantidadObj != null) {
                    cantidadInscripciones = Long.parseLong(cantidadObj.toString());
                }
            }
        } catch (Exception e) {
            log.warn("No se pudo obtener ingresos de servicios basicos para {}: {}", fecha, e.getMessage());
        }

        return IngresoDiarioDTO.builder()
                .totalPagoLetras(totalLetras)
                .cantidadPagoLetras(cantidadLetras)
                .totalPagoMoras(totalMoras)
                .cantidadPagoMoras(cantidadMoras)
                .totalPagoIniciales(totalIniciales)
                .cantidadPagoIniciales(cantidadIniciales)
                .totalInscripcionesServicios(totalInscripciones)
                .cantidadInscripcionesServicios(cantidadInscripciones)
                .totalGeneral(totalLetras.add(totalMoras).add(totalIniciales).add(totalInscripciones))
                .build();
    }

    @Override
    @Cacheable(value = "dashboardMensual", key = "#desde + '_' + #hasta")
    public List<IngresoMensualDTO> getIngresosPorMes(LocalDate desde, LocalDate hasta) {
        LocalDateTime desdeHora = desde.atStartOfDay();
        LocalDateTime hastaHora = hasta.plusDays(1).atStartOfDay();

        Map<String, IngresoMensualDTO> mapa = new HashMap<>();

        cargarTotalesPorFuente(mapa, pagoLetraRepository.sumImportePagadoGroupedByMonth(desdeHora, hastaHora),
            (dto, total) -> dto.setTotalPagoLetras(total));
        cargarTotalesPorFuente(mapa, pagoMoraRepository.sumImportePagadoGroupedByMonth(desdeHora, hastaHora),
            (dto, total) -> dto.setTotalPagoMoras(total));
        cargarTotalesPorFuente(mapa, pagoInicialRepository.sumImportePagadoGroupedByMonth(desdeHora, hastaHora),
            (dto, total) -> dto.setTotalPagoIniciales(total));

        cargarDesglose(mapa, pagoLetraRepository.sumByMonthAndComprobanteType(desdeHora, hastaHora));
        cargarDesglose(mapa, pagoMoraRepository.sumByMonthAndComprobanteType(desdeHora, hastaHora));
        cargarDesglose(mapa, pagoInicialRepository.sumByMonthAndComprobanteType(desdeHora, hastaHora));

        cargarDesgloseMedioPago(mapa, pagoLetraRepository.sumByMonthAndMedioPago(desdeHora, hastaHora));
        cargarDesgloseMedioPago(mapa, pagoMoraRepository.sumByMonthAndMedioPago(desdeHora, hastaHora));
        cargarDesgloseMedioPago(mapa, pagoInicialRepository.sumByMonthAndMedioPago(desdeHora, hastaHora));

        String[] mesesEspanol = {"Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
            "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"};

        List<IngresoMensualDTO> ingresos = mapa.values().stream()
            .peek(dto -> {
                dto.setEtiqueta(mesesEspanol[dto.getMes() - 1] + " " + dto.getAnio());
                dto.setTotalGeneral(
                    dto.getTotalPagoLetras()
                        .add(dto.getTotalPagoMoras())
                        .add(dto.getTotalPagoIniciales())
                        .add(dto.getTotalInscripcionesServicios())
                );
            })
            .sorted((a, b) -> {
                int cmp = Integer.compare(a.getAnio(), b.getAnio());
                return cmp != 0 ? cmp : Integer.compare(a.getMes(), b.getMes());
            })
            .collect(Collectors.toList());

        try {
            List<Map<String, Object>> inscripcionesPorMes =
                    inscripcionClient.obtenerIngresosPorMes(desde.toString(), hasta.toString());

            if (inscripcionesPorMes != null) {
                for (Map<String, Object> fila : inscripcionesPorMes) {
                    int mes = Integer.parseInt(fila.get("mes").toString());
                    int anio = Integer.parseInt(fila.get("anio").toString());
                    BigDecimal total = new BigDecimal(fila.get("total").toString());

                    for (IngresoMensualDTO dto : ingresos) {
                        if (dto.getMes() == mes && dto.getAnio() == anio) {
                            dto.setTotalInscripcionesServicios(total);
                            dto.setTotalGeneral(
                                dto.getTotalPagoLetras()
                                    .add(dto.getTotalPagoMoras())
                                    .add(dto.getTotalPagoIniciales())
                                    .add(total)
                            );
                            break;
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("No se pudieron obtener ingresos mensuales de servicios basicos: {}", e.getMessage());
        }

        return ingresos;
    }

    @FunctionalInterface
    private interface SetterTotal {
        void set(IngresoMensualDTO dto, BigDecimal total);
    }

    private void cargarTotalesPorFuente(Map<String, IngresoMensualDTO> mapa,
                                          List<Object[]> resultados, SetterTotal setter) {
        for (Object[] fila : resultados) {
            int mes = ((Number) fila[0]).intValue();
            int anio = ((Number) fila[1]).intValue();
            BigDecimal total = (BigDecimal) fila[2];
            String clave = anio + "-" + mes;
            setter.set(mapa.computeIfAbsent(clave, k -> crearVacio(mes, anio)), total);
        }
    }

    private void cargarDesglose(Map<String, IngresoMensualDTO> mapa, List<Object[]> resultados) {
        for (Object[] fila : resultados) {
            int mes = ((Number) fila[0]).intValue();
            int anio = ((Number) fila[1]).intValue();
            String tipo = (String) fila[2];
            BigDecimal total = (BigDecimal) fila[3];
            String clave = anio + "-" + mes;
            IngresoMensualDTO dto = mapa.computeIfAbsent(clave, k -> crearVacio(mes, anio));
            if ("BOLETA".equals(tipo)) {
                dto.setTotalBoleta(dto.getTotalBoleta().add(total));
            } else {
                dto.setTotalRecibo(dto.getTotalRecibo().add(total));
            }
        }
    }

    private void cargarDesgloseMedioPago(Map<String, IngresoMensualDTO> mapa, List<Object[]> resultados) {
        for (Object[] fila : resultados) {
            int mes = ((Number) fila[0]).intValue();
            int anio = ((Number) fila[1]).intValue();
            String tipo = (String) fila[2];
            BigDecimal total = (BigDecimal) fila[3];
            String clave = anio + "-" + mes;
            IngresoMensualDTO dto = mapa.computeIfAbsent(clave, k -> crearVacio(mes, anio));
            if ("EFECTIVO".equals(tipo)) {
                dto.setTotalEfectivo(dto.getTotalEfectivo().add(total));
            } else {
                dto.setTotalBancario(dto.getTotalBancario().add(total));
            }
        }
    }

    private IngresoMensualDTO crearVacio(int mes, int anio) {
        return IngresoMensualDTO.builder()
                .mes(mes)
                .anio(anio)
                .etiqueta("")
                .totalPagoLetras(BigDecimal.ZERO)
                .totalPagoMoras(BigDecimal.ZERO)
                .totalPagoIniciales(BigDecimal.ZERO)
                .totalInscripcionesServicios(BigDecimal.ZERO)
                .totalGeneral(BigDecimal.ZERO)
                .totalBoleta(BigDecimal.ZERO)
                .totalRecibo(BigDecimal.ZERO)
                .totalEfectivo(BigDecimal.ZERO)
                .totalBancario(BigDecimal.ZERO)
                .build();
    }
}
