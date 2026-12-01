package com.Inmobiliaria.demo.repository;

import com.Inmobiliaria.demo.entity.PagoInicial;
import com.Inmobiliaria.demo.enums.TipoOrigenComprobante;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PagoInicialRepository extends JpaRepository<PagoInicial, Integer> {

    Optional<PagoInicial> findByContratoIdContrato(Integer idContrato);

    /** Batch: IDs de contrato que ya tienen inicial pagada (para comisiones). */
    @Query("SELECT p.contrato.idContrato FROM PagoInicial p " +
           "WHERE p.contrato.idContrato IN :ids")
    List<Integer> findContratosConInicialPagada(@Param("ids") java.util.Collection<Integer> ids);

    // ── Para generación de PDF: evita LazyInitializationException cargando
    //    comprobante + contrato + clientes + cliente + usuario. Hibernate no
    //    permite JOIN FETCH de dos colecciones (clientes + lotes) en la misma
    //    query, por eso se separa en 2 métodos.

    @Query("SELECT p FROM PagoInicial p " +
           "JOIN FETCH p.comprobante c " +
           "JOIN FETCH p.contrato co " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "LEFT JOIN FETCH co.usuario u " +
           "WHERE co.idContrato = :idContrato")
    Optional<PagoInicial> findByContratoIdConClientesYComprobante(@Param("idContrato") Integer idContrato);

    @Query("SELECT p FROM PagoInicial p " +
           "JOIN FETCH p.contrato co " +
           "LEFT JOIN FETCH co.lotes cl " +
           "LEFT JOIN FETCH cl.lote l " +
           "LEFT JOIN FETCH l.programa prog " +
           "WHERE co.idContrato = :idContrato")
    Optional<PagoInicial> findByContratoIdConLotes(@Param("idContrato") Integer idContrato);

    @Query("SELECT DISTINCT p FROM PagoInicial p " +
           "JOIN FETCH p.comprobante c " +
           "JOIN FETCH p.contrato co " +
           "LEFT JOIN FETCH co.lotes cl " +
           "LEFT JOIN FETCH cl.lote l " +
           "LEFT JOIN FETCH l.programa prog " +
           "WHERE c.tipoOrigen = :origen " +
           "ORDER BY p.fechaPago DESC")
    List<PagoInicial> findAllByComprobanteOrigen(@Param("origen") TipoOrigenComprobante origen);

    // ── Dashboard ─────────────────────────────────────────────────────────────

    @Query(value =
        "SELECT COALESCE(SUM(importe_pagado), 0) " +
        "FROM pago_inicial " +
        "WHERE fecha_pago >= :desde AND fecha_pago < :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    BigDecimal sumImportePagadoByFechaRango(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    @Query(value =
        "SELECT COUNT(*) " +
        "FROM pago_inicial " +
        "WHERE fecha_pago >= :desde AND fecha_pago < :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    long countByFechaRango(
            @Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    // ── Reporte ingresos ──────────────────────────────────────────────────────

    default List<PagoInicial> findByFechaPagoBetween(LocalDate desde, LocalDate hasta) {
        return buscarEntreRango(desde.atStartOfDay(), hasta.plusDays(1).atStartOfDay());
    }

    @Query("SELECT DISTINCT p FROM PagoInicial p " +
           "JOIN FETCH p.contrato co " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "LEFT JOIN FETCH p.comprobante c " +
           "WHERE p.fechaPago >= :desde AND p.fechaPago < :hasta " +
           "ORDER BY p.fechaPago ASC")
    List<PagoInicial> buscarEntreRango(@Param("desde") java.time.LocalDateTime desde,
                                       @Param("hasta") java.time.LocalDateTime hasta);

    @Query(value =
        "SELECT MONTH(fecha_pago) AS mes, YEAR(fecha_pago) AS anio, " +
        "COALESCE(SUM(importe_pagado), 0) AS total " +
        "FROM pago_inicial " +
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
        "FROM pago_inicial p " +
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
        "FROM pago_inicial " +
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
        "FROM pago_inicial " +
        "WHERE DATE(fecha_pago) BETWEEN :desde AND :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    BigDecimal sumImportePagadoByRango(
            @Param("desde") LocalDate desde,
            @Param("hasta") LocalDate hasta);

    @Query(value =
        "SELECT COUNT(*) " +
        "FROM pago_inicial " +
        "WHERE DATE(fecha_pago) BETWEEN :desde AND :hasta " +
        "AND (anulado = false OR anulado IS NULL)",
        nativeQuery = true)
    long countByFechaPagoBetween(
            @Param("desde") LocalDate desde,
            @Param("hasta") LocalDate hasta);

    // ── ADMIN: Listado general con filtros opcionales ─────────────────────────

    @Query("SELECT DISTINCT p FROM PagoInicial p " +
           "JOIN FETCH p.contrato co " +
           "LEFT JOIN FETCH co.separacion " +
           "LEFT JOIN FETCH co.vendedor " +
           "LEFT JOIN FETCH co.usuario " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "LEFT JOIN FETCH p.comprobante c " +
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
            "AND   (:desde IS NULL OR p.fechaPago >= :desde) " +
             "AND   (:hasta IS NULL OR p.fechaPago < :hasta) " +
             "ORDER BY p.fechaPago DESC, c.tipoComprobante, c.numeroCompleto")
    List<PagoInicial> buscarTodos(
            @Param("numeroComprobante") String numeroComprobante,
            @Param("manzana")          String manzana,
            @Param("numeroLote")       String numeroLote,
            @Param("idPrograma")       Integer idPrograma,
            @Param("desde")            java.time.LocalDateTime desde,
            @Param("hasta")            java.time.LocalDateTime hasta);

    /** Wrapper: desde/hasta en LocalDate (inclusive) → rango DATETIME. */
    default List<PagoInicial> findTodos(
            String numeroComprobante, String manzana, String numeroLote, Integer idPrograma,
            LocalDate desde, LocalDate hasta) {
        return buscarTodos(numeroComprobante, manzana, numeroLote, idPrograma,
                desde != null ? desde.atStartOfDay() : null,
                hasta != null ? hasta.plusDays(1).atStartOfDay() : null);
    }

    // ── Reporte ingreso detallado ─────────────────────────────────────────────

    /** Batch: contrato + titular + cliente por ids de pago (evita N+1). */
    @Query("SELECT DISTINCT p FROM PagoInicial p " +
           "JOIN FETCH p.contrato co " +
           "LEFT JOIN FETCH co.clientes cc " +
           "LEFT JOIN FETCH cc.cliente cli " +
           "WHERE p.idPagoInicial IN :ids")
    List<PagoInicial> buscarPorIdsConClientes(@Param("ids") List<Integer> ids);
}