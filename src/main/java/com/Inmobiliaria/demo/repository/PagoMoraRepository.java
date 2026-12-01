package com.Inmobiliaria.demo.repository;

import com.Inmobiliaria.demo.entity.PagoMora;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface PagoMoraRepository extends JpaRepository<PagoMora, Integer> {

    List<PagoMora> findByMoraIdMora(Integer idMora);

    @Query("SELECT pm FROM PagoMora pm " +
           "JOIN pm.mora m " +
           "JOIN m.letra l " +
           "WHERE l.contrato.idContrato = :idContrato " +
           "ORDER BY pm.fechaPago DESC")
    List<PagoMora> findByContratoId(@Param("idContrato") Integer idContrato);

    @Query("SELECT pm FROM PagoMora pm " +
           "WHERE pm.comprobante.idComprobante = :idComprobante")
    List<PagoMora> findByComprobanteId(@Param("idComprobante") Long idComprobante);

    @Query("SELECT pm FROM PagoMora pm " +
           "WHERE pm.comprobante.numeroCompleto = :numeroCompleto")
    List<PagoMora> findByComprobanteNumeroCompleto(@Param("numeroCompleto") String numeroCompleto);

    /** Fecha de negocio (LocalDate) → rango DATETIME [00:00, día siguiente). */
    default List<PagoMora> findByFechaPago(LocalDate fecha) {
        return buscarEntreFechasPago(fecha.atStartOfDay(), fecha.plusDays(1).atStartOfDay());
    }

    @Query("SELECT pm FROM PagoMora pm " +
           "WHERE pm.fechaPago >= :desde AND pm.fechaPago < :hasta")
    List<PagoMora> buscarEntreFechasPago(@Param("desde") java.time.LocalDateTime desde,
                                         @Param("hasta") java.time.LocalDateTime hasta);

    // ── Dashboard ─────────────────────────────────────────────────────────────

    @Query(value =
        "SELECT COALESCE(SUM(importe_pagado), 0) " +
        "FROM pago_mora " +
        "WHERE fecha_pago >= :desde AND fecha_pago < :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    BigDecimal sumImportePagadoByFechaRango(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    @Query(value =
        "SELECT COUNT(*) " +
        "FROM pago_mora " +
        "WHERE fecha_pago >= :desde AND fecha_pago < :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    long countByFechaRango(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    // ── Reporte ingresos ──────────────────────────────────────────────────────

    default List<PagoMora> findByFechaPagoBetween(LocalDate desde, LocalDate hasta) {
        return buscarEntreRango(desde.atStartOfDay(), hasta.plusDays(1).atStartOfDay());
    }

    @Query("SELECT pm FROM PagoMora pm " +
           "JOIN FETCH pm.mora m " +
           "JOIN FETCH m.letra l " +
           "JOIN FETCH l.contrato co " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "LEFT JOIN FETCH pm.comprobante c " +
           "WHERE pm.fechaPago >= :desde AND pm.fechaPago < :hasta " +
           "ORDER BY pm.fechaPago ASC")
    List<PagoMora> buscarEntreRango(@Param("desde") java.time.LocalDateTime desde,
                                    @Param("hasta") java.time.LocalDateTime hasta);

    @Query(value =
        "SELECT MONTH(fecha_pago) AS mes, YEAR(fecha_pago) AS anio, " +
        "COALESCE(SUM(importe_pagado), 0) AS total " +
        "FROM pago_mora " +
        "WHERE fecha_pago >= :desde AND fecha_pago < :hasta " +
        "AND (anulado = false OR anulado IS NULL) " +
        "GROUP BY YEAR(fecha_pago), MONTH(fecha_pago) " +
        "ORDER BY anio, mes",
        nativeQuery = true)
    List<Object[]> sumImportePagadoGroupedByMonth(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    @Query(value =
        "SELECT MONTH(p.fecha_pago) AS mes, YEAR(p.fecha_pago) AS anio, " +
        "CASE WHEN c.tipo_comprobante = 'BOLETA' THEN 'BOLETA' ELSE 'RECIBO' END AS tipo, " +
        "COALESCE(SUM(p.importe_pagado), 0) AS total " +
        "FROM pago_mora p " +
        "LEFT JOIN comprobante c ON p.id_comprobante = c.id_comprobante " +
        "WHERE p.fecha_pago >= :desde AND p.fecha_pago < :hasta " +
        "AND (p.anulado = false OR p.anulado IS NULL) " +
        "GROUP BY YEAR(p.fecha_pago), MONTH(p.fecha_pago), " +
        "CASE WHEN c.tipo_comprobante = 'BOLETA' THEN 'BOLETA' ELSE 'RECIBO' END " +
        "ORDER BY anio, mes",
        nativeQuery = true)
    List<Object[]> sumByMonthAndComprobanteType(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    @Query(value =
        "SELECT MONTH(fecha_pago) AS mes, YEAR(fecha_pago) AS anio, " +
        "CASE WHEN medio_pago = 'EFECTIVO' THEN 'EFECTIVO' ELSE 'BANCARIO' END AS tipo, " +
        "COALESCE(SUM(importe_pagado), 0) AS total " +
        "FROM pago_mora " +
        "WHERE fecha_pago >= :desde AND fecha_pago < :hasta " +
        "AND (anulado = false OR anulado IS NULL) " +
        "GROUP BY YEAR(fecha_pago), MONTH(fecha_pago), " +
        "CASE WHEN medio_pago = 'EFECTIVO' THEN 'EFECTIVO' ELSE 'BANCARIO' END " +
        "ORDER BY anio, mes",
        nativeQuery = true)
    List<Object[]> sumByMonthAndMedioPago(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    @Query(value =
        "SELECT COALESCE(SUM(importe_pagado), 0) " +
        "FROM pago_mora " +
        "WHERE DATE(fecha_pago) BETWEEN :desde AND :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    BigDecimal sumImportePagadoByRango(
            @Param("desde") LocalDate desde,
            @Param("hasta") LocalDate hasta);

    @Query(value =
        "SELECT COUNT(*) " +
        "FROM pago_mora " +
        "WHERE DATE(fecha_pago) BETWEEN :desde AND :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    long countByFechaPagoBetween(
            @Param("desde") LocalDate desde,
            @Param("hasta") LocalDate hasta);

    // ── ADMIN: Listado general con filtros opcionales ─────────────────────────

    @Query("SELECT DISTINCT pm FROM PagoMora pm " +
           "JOIN FETCH pm.mora m " +
           "JOIN FETCH m.letra l " +
           "LEFT JOIN FETCH l.distrito " +
           "JOIN FETCH l.contrato co " +
           "LEFT JOIN FETCH co.separacion " +
           "LEFT JOIN FETCH co.vendedor " +
           "LEFT JOIN FETCH co.usuario " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "LEFT JOIN FETCH pm.comprobante c " +
           "LEFT JOIN FETCH co.lotes cl " +
           "LEFT JOIN FETCH cl.lote lot " +
           "LEFT JOIN FETCH lot.programa prog " +
           "WHERE (:numeroComprobante IS NULL OR " +
           "       (c IS NOT NULL AND LOWER(c.numeroCompleto) LIKE LOWER(CONCAT('%', :numeroComprobante, '%')))) " +
           "AND   (:manzana IS NULL OR " +
           "       (lot IS NOT NULL AND LOWER(lot.manzana) = LOWER(:manzana))) " +
           "AND   (:numeroLote IS NULL OR " +
           "       (lot IS NOT NULL AND LOWER(lot.numeroLote) = LOWER(:numeroLote))) " +
           "AND   (:idPrograma IS NULL OR " +
           "       (prog IS NOT NULL AND prog.idPrograma = :idPrograma)) " +
            "AND   (:desde IS NULL OR pm.fechaPago >= :desde) " +
             "AND   (:hasta IS NULL OR pm.fechaPago < :hasta) " +
             "ORDER BY pm.fechaPago DESC, c.tipoComprobante, c.numeroCompleto")
    List<PagoMora> buscarTodos(
            @Param("numeroComprobante") String numeroComprobante,
            @Param("manzana")          String manzana,
            @Param("numeroLote")       String numeroLote,
            @Param("idPrograma")       Integer idPrograma,
            @Param("desde")            java.time.LocalDateTime desde,
            @Param("hasta")            java.time.LocalDateTime hasta);

    /** Wrapper: desde/hasta en LocalDate (inclusive) → rango DATETIME. */
    default List<PagoMora> findTodos(
            String numeroComprobante, String manzana, String numeroLote, Integer idPrograma,
            LocalDate desde, LocalDate hasta) {
        return buscarTodos(numeroComprobante, manzana, numeroLote, idPrograma,
                desde != null ? desde.atStartOfDay() : null,
                hasta != null ? hasta.plusDays(1).atStartOfDay() : null);
    }

    // ── Reporte ingreso detallado ─────────────────────────────────────────────

    /** Batch: mora → letra → contrato + titular + cliente por ids de pago. */
    @Query("SELECT DISTINCT pm FROM PagoMora pm " +
           "JOIN FETCH pm.mora m " +
           "JOIN FETCH m.letra l " +
           "JOIN FETCH l.contrato co " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "WHERE pm.idPagoMora IN :ids")
    List<PagoMora> buscarPorIdsConClientes(@Param("ids") List<Integer> ids);
}