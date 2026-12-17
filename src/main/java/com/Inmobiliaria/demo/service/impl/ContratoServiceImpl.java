package com.Inmobiliaria.demo.service.impl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import com.Inmobiliaria.demo.util.FechasUtil;
import com.Inmobiliaria.demo.util.MedioPagoUtil;
import java.time.format.DateTimeFormatter;

import org.modelmapper.ModelMapper;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.Inmobiliaria.demo.dto.*;
import com.Inmobiliaria.demo.dto.TransferenciaResponseDTO;
import com.Inmobiliaria.demo.entity.*;
import com.Inmobiliaria.demo.enums.EmpresaMarca;
import com.Inmobiliaria.demo.enums.EstadoLetra;
import com.Inmobiliaria.demo.enums.EstadoLote;
import com.Inmobiliaria.demo.enums.EstadoContrato;
import com.Inmobiliaria.demo.enums.EstadoSeparacion;
import com.Inmobiliaria.demo.enums.TipoContrato;
import com.Inmobiliaria.demo.enums.TipoComprobante;
import com.Inmobiliaria.demo.enums.TipoOrigenComprobante;
import com.Inmobiliaria.demo.enums.Moneda;
import com.Inmobiliaria.demo.enums.TipoPropietario;
import com.Inmobiliaria.demo.repository.ContratoRepository;
import com.Inmobiliaria.demo.repository.ContratoClienteRepository;
import com.Inmobiliaria.demo.repository.LetraCambioRepository;
import com.Inmobiliaria.demo.repository.PagoInicialRepository;
import com.Inmobiliaria.demo.repository.PagoInscripcionComprobanteRepository;
import com.Inmobiliaria.demo.repository.PagoLetraRepository;
import com.Inmobiliaria.demo.repository.MoraRepository;
import com.Inmobiliaria.demo.repository.ComisionVendedorRepository;
import com.Inmobiliaria.demo.repository.PagoComisionVendedorRepository;
import com.Inmobiliaria.demo.entity.Voucher;
import com.Inmobiliaria.demo.service.*;
import com.Inmobiliaria.demo.exception.NegocioException;
import com.Inmobiliaria.demo.util.ContratoFloridaPdf;
import com.Inmobiliaria.demo.util.ContratoContadoFloridaPdf;
import com.Inmobiliaria.demo.util.ContratoNapolePdfMerruic;
import com.Inmobiliaria.demo.util.ContratoVillaRealIIContadoMerruic;
import com.Inmobiliaria.demo.util.ContratoVillaRealIIMerruic;
import com.Inmobiliaria.demo.util.ContratoPalmasDeMallorcaPdfMerruic;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@CacheConfig(cacheNames = "contratos")
@RequiredArgsConstructor
public class ContratoServiceImpl implements ContratoService {

    private final ContratoRepository contratoRepository;
    private final ContratoClienteRepository contratoClienteRepository;
    private final ContratoClienteService contratoClienteService;
    private final ContratoLoteService contratoLoteService;
    private final ClienteService clienteService;
    private final LoteService loteService;
    private final UsuarioService usuarioService;
    private final SeparacionService separacionService;
    private final VendedorService vendedorService;
    private final LetraCambioRepository letraCambioRepository;
    private final PagoLetraRepository pagoLetraRepository;
    private final PagoInicialRepository pagoInicialRepository;
    private final PagoInscripcionComprobanteRepository pagoInscripcionComprobanteRepository;
    private final ModelMapper modelMapper;
    private final ComprobanteService comprobanteService;
    private final ComisionVendedorService comisionVendedorService;

    private final SunatEnvioService            sunatEnvioService;
    private final Cloudinary                   cloudinary;
    private final com.Inmobiliaria.demo.repository.VoucherRepository voucherRepository;
    private final NotificacionAdminEmailService notificacionAdminEmailService;
    private final MoraRepository                 moraRepository;
    private final ComisionVendedorRepository     comisionRepository;
    private final PagoComisionVendedorRepository pagoComisionRepository;
    private final EmpresaService                 empresaService;

    private void setearValoresPorDefecto(Contrato contrato) {
        if (contrato.getTipoContrato() == TipoContrato.CONTADO) {
            contrato.setCantidadLetras(0);
            contrato.setInicial(BigDecimal.ZERO);
            contrato.setSaldo(BigDecimal.ZERO);
            contrato.setEstadoContrato(EstadoContrato.CANCELADO);
        }
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "contratos", allEntries = true),
            @CacheEvict(value = "lotes", allEntries = true) })
    public ContratoResponseDTO guardarContrato(ContratoRequestDTO requestDTO, Principal principal) {
        List<Integer> idsLotesAValidar;
        if (requestDTO.getIdSeparacion() != null) {
            Separacion separacion = separacionService.buscarPorId(requestDTO.getIdSeparacion());
            if (separacion == null) {
                throw new NegocioException("La separacion con ID " + requestDTO.getIdSeparacion() + " no existe.");
            }
            idsLotesAValidar = separacion.getLotes().stream()
                    .map(sl -> sl.getLote().getIdLote()).collect(Collectors.toList());
        } else {
            idsLotesAValidar = requestDTO.getIdLotes();
        }

        if (idsLotesAValidar != null) {
            for (Integer idLote : idsLotesAValidar) {
                Lote loteDB = loteService.obtenerLotePorId(idLote);
                if (loteDB != null) {
                    java.util.List<EstadoContrato> estadosTerminales = java.util.Arrays.asList(
                        EstadoContrato.TRANSFERIDO, EstadoContrato.RENUNCIA,
                        EstadoContrato.RESUELTO, EstadoContrato.CANCELADO
                    );
                    boolean duplicado = contratoRepository.existeContratoDuplicado(
                        loteDB.getPrograma().getIdPrograma(), loteDB.getManzana(),
                        loteDB.getNumeroLote(), estadosTerminales
                    );
                    if (duplicado) {
                        throw new NegocioException("El lote " + loteDB.getNumeroLote() +
                            " de la Manzana " + loteDB.getManzana() +
                            " en el programa " + loteDB.getPrograma().getNombrePrograma() +
                            " ya tiene un contrato activo registrado.");
                    }
                }
            }
        }

        Contrato contrato = modelMapper.map(requestDTO, Contrato.class);
        // El request trae `clientes` (List<ContratoClienteRequestDTO>) que ModelMapper
        // intenta mapear a `Contrato.clientes` creando ContratoCliente con cliente=null
        // (el DTO solo lleva idCliente/tipoPropietario). Se limpian aquí para que la
        // asociación real la construya asociarClientesAlContrato() más adelante.
        contrato.setClientes(null);
        if (contrato.getMoneda() == null) contrato.setMoneda(Moneda.USD);

        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        LocalDate localDate = LocalDate.parse(requestDTO.getFechaContrato(), dateFormatter);
        contrato.setFechaContrato(localDate);

        Vendedor vendedor = null;
        if (requestDTO.getIdSeparacion() != null) {
            Separacion separacion = separacionService.buscarPorId(requestDTO.getIdSeparacion());
            if (separacion != null) { contrato.setSeparacion(separacion); vendedor = separacion.getVendedor(); }
        } else if (requestDTO.getIdVendedor() != null) {
            vendedor = vendedorService.obtenerVendedorPorId(requestDTO.getIdVendedor())
                    .orElseThrow(() -> new NegocioException("Vendedor no encontrado"));
        }
        contrato.setVendedor(vendedor);
        contrato.setUsuario(usuarioService.buscarByUsuario(principal.getName()));
        setearValoresPorDefecto(contrato);
        Contrato contratoGuardado;
        contrato.setPagoInicial(null); // Evitar que ModelMapper mapee PagoInicialRequestDTO → PagoInicial transient
        contratoGuardado = contratoRepository.save(contrato);

        // ── Crear comisión de vendedor (si aplica: financiado + vendedor con %) ──
        String sunatAdvertencia = null;
        try {
            comisionVendedorService.crearComisionSiAplica(contratoGuardado);
        } catch (Exception e) {
            log.warn("No se pudo crear la comisión para el contrato {}: {}",
                    contratoGuardado.getIdContrato(), e.getMessage());
        }

        // ── Registrar pago de la inicial / pago al contado ──────────────────
        // FINANCIADO: aplica con inicial > 0 y pagoInicial informado.
        // CONTADO: el "pago inicial" es el pago total (al contado) — se usa el mismo
        // flujo de comprobante (boleta/recibo) y de anulación.
        boolean esFinanciadoConInicial = contratoGuardado.getTipoContrato() == TipoContrato.FINANCIADO
                && contratoGuardado.getInicial() != null
                && contratoGuardado.getInicial().compareTo(BigDecimal.ZERO) > 0;
        boolean esContadoConPago = contratoGuardado.getTipoContrato() == TipoContrato.CONTADO;

        if (requestDTO.getPagoInicial() != null
                && (esFinanciadoConInicial || esContadoConPago)) {

        	PagoInicialRequestDTO piReq = requestDTO.getPagoInicial();
            LocalDate fechaPagoInicial = piReq.getFechaPago() != null ? piReq.getFechaPago() : LocalDate.now();

            if (MedioPagoUtil.esBancario(piReq.getMedioPago()) && piReq.getFechaOperacion() == null) {
                throw new NegocioException(
                    "Para pagos con " + piReq.getMedioPago() + " la fecha de operación es obligatoria.");
            }

        	PagoInicial pago = new PagoInicial();
        	pago.setContrato(contratoGuardado);
        	pago.setImportePagado(piReq.getImportePagado());
        	pago.setFechaPago(FechasUtil.aFechaHora(fechaPagoInicial));
        	pago.setFechaOperacion(piReq.getFechaOperacion() != null
                ? FechasUtil.aFechaHora(piReq.getFechaOperacion(), piReq.getHoraOperacion()) : null);
        	pago.setMedioPago(piReq.getMedioPago());
        	pago.setNumeroOperacion(piReq.getNumeroOperacion());
        	pago.setObservaciones(piReq.getObservaciones());

            // ── PASO 1: guardar PagoInicial SIN comprobante todavía ──────────
            PagoInicial pagoGuardado = pagoInicialRepository.save(pago);

            // ── PASO 2: ahora que pagoGuardado tiene ID, generar comprobante ──
            if (piReq.getTipoComprobante() != null) {
                // ── Comprobante inicial (enviar a API-SUNAT antes de guardar si es BOLETA) ──
                Comprobante compInicial = comprobanteService.generarComprobanteConNumero(
                    piReq.getTipoComprobante(),
                    TipoOrigenComprobante.PAGO_INICIAL,
                    pagoGuardado.getIdPagoInicial(), // referencia: id del pago inicial
                    pagoGuardado.getImportePagado(),
                    fechaPagoInicial,
                    piReq.getNumeroComprobantePersonalizado()
                );

                // Si es BOLETA con serie B (B001), enviar a API-SUNAT ANTES de guardar en BD
                // Serie E (EB01) se registra localmente como RECIBO (igual que pago de letras)
                if (piReq.getTipoComprobante() == TipoComprobante.BOLETA
                        && compInicial.getSerie() != null
                        && compInicial.getSerie().startsWith("B")) {

                    // El cliente todavía NO está asociado al contrato (se asocia más abajo),
                    // así que se obtiene del request / de la separación.
                    Cliente cliente = null;
                    if (requestDTO.getIdSeparacion() != null) {
                        Separacion sep = separacionService.buscarPorId(requestDTO.getIdSeparacion());
                        if (sep != null && sep.getClientes() != null && !sep.getClientes().isEmpty()) {
                            cliente = sep.getClientes().iterator().next().getCliente();
                        }
                    } else if (requestDTO.getIdClientes() != null && !requestDTO.getIdClientes().isEmpty()) {
                        cliente = clienteService.buscarClientePorId(requestDTO.getIdClientes().get(0));
                    }
                    if (cliente == null) {
                        throw new NegocioException(
                                "No se pudo determinar el cliente para emitir la boleta de la inicial.");
                    }

                    String descripcion = (contratoGuardado.getTipoContrato() == TipoContrato.CONTADO)
                            ? "Pago al contado de contrato"
                            : "Pago inicial de contrato";
                    compInicial.setDescripcion(descripcion);
                    Map<String, Object> sunatRespuesta = sunatEnvioService.enviarBoleta(
                            cliente, contratoGuardado, compInicial,
                            pagoGuardado.getImportePagado(), descripcion,
                            null);

                    // Manejar respuesta de SUNAT
                    String estadoSunat = sunatRespuesta != null
                            ? (String) sunatRespuesta.get("estadoSunat") : null;
                    String codigoError = sunatRespuesta != null
                            ? (String) sunatRespuesta.get("codigoError") : null;

                    if ("ERROR".equals(estadoSunat)) {
                        if ("0111".equals(codigoError)) {
                            compInicial.setEstadoSunat("RECHAZADA");
                            compInicial.setSunatError("0111");
                            sunatAdvertencia = "Pago registrado. La boleta " + compInicial.getNumeroCompleto()
                                + " está pendiente de aceptación SUNAT (error 0111). Se reintentará automáticamente.";
                            log.warn("Boleta inicial {} RECHAZADA (0111). Se reintentará.",
                                    compInicial.getNumeroCompleto());
                        } else {
                            String msg = (String) sunatRespuesta.getOrDefault("mensaje", "Error SUNAT");
                            throw new NegocioException("SUNAT rechazó la boleta: " + msg);
                        }
                    } else if ("ACEPTADA".equals(estadoSunat)) {
                        compInicial.setEstadoSunat("ACEPTADA");
                        String hash = (String) sunatRespuesta.get("hash");
                        String cdrZip = (String) sunatRespuesta.get("cdrZip");
                        if (hash != null && !hash.isBlank()) compInicial.setHashCdr(hash);
                        if (cdrZip != null && !cdrZip.isBlank()) compInicial.setCdrBase64(cdrZip);
                    } else {
                        compInicial.setEstadoSunat("PENDIENTE");
                    }
                }

                pagoGuardado.setComprobante(compInicial);
                contratoGuardado.setComprobanteInicial(compInicial);
                pagoGuardado = pagoInicialRepository.save(pagoGuardado);
            }

            // ── PASO 3: enlazar el pago (con comprobante) al contrato ────────
            contratoGuardado.setPagoInicial(pagoGuardado);
            contratoGuardado = contratoRepository.save(contratoGuardado);

            PagoInicial finalPagoInicial = pagoGuardado;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    notificarAdminPagoInicial(finalPagoInicial);
                }
            });
        }
        // ── Fin registro pago inicial ──────────────────────────────────────────

        final Contrato contratoFinal = contratoGuardado;

        List<ContratoClienteRequestDTO> clientesConRol;
        if (requestDTO.getIdSeparacion() != null) {
            Separacion separacion = contratoFinal.getSeparacion();
            separacion.setEstado(EstadoSeparacion.CONCRETADO);
            separacionService.actualizarSeparacion(separacion);
            // Conserva el rol que se asignó en la separación (TITULAR, AVAL, etc.)
            clientesConRol = separacion.getClientes().stream()
                    .map(sc -> new ContratoClienteRequestDTO(
                            sc.getCliente().getIdCliente(), sc.getTipoPropietario()))
                    .collect(Collectors.toList());
            separacion.getLotes().stream().map(sl -> sl.getLote().getIdLote())
                    .forEach(idLote -> registrarLoteEnContrato(contratoFinal, idLote));
        } else {
            clientesConRol = resolverClientesConRol(requestDTO);
            if (requestDTO.getIdLotes() != null)
                requestDTO.getIdLotes().forEach(idLote -> registrarLoteEnContrato(contratoFinal, idLote));
        }

        asociarClientesAlContrato(contratoFinal, clientesConRol);
        ContratoResponseDTO responseDTO = mapToContratoResponseDTO(contratoFinal);
        if (sunatAdvertencia != null && responseDTO.getPagoInicial() != null) {
            responseDTO.getPagoInicial().setSunatAdvertencia(sunatAdvertencia);
        }
        return responseDTO;
    }

    /**
     * Resuelve la lista de clientes con su rol desde el request.
     * Prioriza {@link ContratoRequestDTO#getClientes()} (con rol); si viene vacío
     * usa {@link ContratoRequestDTO#getIdClientes()} como fallback (todos TITULAR,
     * comportamiento histórico de compatibilidad).
     */
    private List<ContratoClienteRequestDTO> resolverClientesConRol(ContratoRequestDTO requestDTO) {
        if (requestDTO.getClientes() != null && !requestDTO.getClientes().isEmpty()) {
            return requestDTO.getClientes();
        }
        if (requestDTO.getIdClientes() != null) {
            return requestDTO.getIdClientes().stream()
                    .map(id -> new ContratoClienteRequestDTO(id, TipoPropietario.TITULAR))
                    .collect(Collectors.toList());
        }
        return new ArrayList<>();
    }

    /** Asocia los clientes al contrato guardando su rol y orden de aparición.
     *  El TITULAR y demás roles NO-AVAL siempre van antes que los AVALES en el
     *  campo `orden`, para que `getClientes().iterator().next()` (usado en
     *  reportes, correos y cobranza) siga resolviendo al titular principal. */
    private void asociarClientesAlContrato(Contrato contrato, List<ContratoClienteRequestDTO> clientesConRol) {
        if (clientesConRol == null || clientesConRol.isEmpty()) return;
        List<ContratoClienteRequestDTO> ordenados = new ArrayList<>(clientesConRol);
        ordenados.sort(Comparator.comparingInt(c ->
                c.getTipoPropietario() == TipoPropietario.AVAL ? 1 : 0));
        int index = 0;
        for (ContratoClienteRequestDTO req : ordenados) {
            Cliente cliente = clienteService.buscarClientePorId(req.getIdCliente());
            if (cliente == null) continue;
            ContratoCliente cc = new ContratoCliente();
            cc.setId(new ContratoClienteId(contrato.getIdContrato(), req.getIdCliente()));
            cc.setContrato(contrato);
            cc.setCliente(cliente);
            cc.setTipoPropietario(req.getTipoPropietario() != null
                    ? req.getTipoPropietario() : TipoPropietario.TITULAR);
            cc.setOrden(index++);
            contratoClienteService.guardar(cc);
        }
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "contratos", allEntries = true),
            @CacheEvict(value = "lotes", allEntries = true) })
    public ContratoResponseDTO actualizarContrato(Integer id, ContratoRequestDTO requestDTO) {
        Contrato contrato = contratoRepository.findById(id)
                .orElseThrow(() -> new NegocioException("Contrato no encontrado con ID: " + id));

        if (requestDTO.getIdLotes() != null) {
            for (Integer idLote : requestDTO.getIdLotes()) {
                Lote loteDB = loteService.obtenerLotePorId(idLote);
                if (loteDB != null) {
                    java.util.List<EstadoContrato> estadosTerminales = java.util.Arrays.asList(
                        EstadoContrato.TRANSFERIDO, EstadoContrato.RENUNCIA,
                        EstadoContrato.RESUELTO, EstadoContrato.CANCELADO
                    );
                    boolean duplicado = contratoRepository.existeContratoDuplicadoParaOtroContrato(
                        loteDB.getPrograma().getIdPrograma(), loteDB.getManzana(),
                        loteDB.getNumeroLote(), id, estadosTerminales
                    );
                    if (duplicado) {
                        throw new NegocioException("El lote " + loteDB.getNumeroLote() +
                            " de la Manzana " + loteDB.getManzana() +
                            " ya está registrado en OTRO contrato activo.");
                    }
                }
            }
        }

        for (ContratoLote cl : contrato.getLotes()) {
            Lote loteAnterior = cl.getLote();
            loteAnterior.setEstado(EstadoLote.Disponible);
            loteService.actualizarLote(loteAnterior);
        }
        contrato.getLotes().clear();

        Moneda monedaNueva    = requestDTO.getMoneda() != null ? requestDTO.getMoneda() : Moneda.USD;
        Moneda monedaActual   = contrato.getMoneda()   != null ? contrato.getMoneda()   : Moneda.USD;

        BigDecimal nuevoMonto    = BigDecimal.valueOf(requestDTO.getMontoTotal());
        BigDecimal nuevoInicial  = BigDecimal.valueOf(requestDTO.getInicial());
        BigDecimal nuevoSaldo    = BigDecimal.valueOf(requestDTO.getSaldo());
        Integer    nuevaCantidad = requestDTO.getCantidadLetras();

        boolean afectaLetras =
            nuevoMonto.compareTo(contrato.getMontoTotal())                    != 0 ||
            nuevoInicial.compareTo(contrato.getInicial())                     != 0 ||
            nuevoSaldo.compareTo(contrato.getSaldo())                         != 0 ||
            !Objects.equals(nuevaCantidad, contrato.getCantidadLetras())          ||
            !monedaNueva.equals(monedaActual);

        boolean tieneLetras = contrato.getLetrasCambio() != null
                           && !contrato.getLetrasCambio().isEmpty();

        if (afectaLetras && tieneLetras) {
            contrato.getLetrasCambio().clear();
        }

        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        LocalDate localDate = LocalDate.parse(requestDTO.getFechaContrato(), dateFormatter);
        contrato.setFechaContrato(localDate);
        contrato.setMontoTotal(nuevoMonto);
        contrato.setInicial(nuevoInicial);
        contrato.setSaldo(nuevoSaldo);
        contrato.setCantidadLetras(nuevaCantidad);
        contrato.setObservaciones(requestDTO.getObservaciones());
        contrato.setMoneda(monedaNueva);

        // ── Actualizar vendedor ────────────────────────────────────────────────
        if (requestDTO.getIdVendedor() != null) {
            Vendedor vendedorActualizado = vendedorService.obtenerVendedorPorId(requestDTO.getIdVendedor())
                    .orElseThrow(() -> new NegocioException("Vendedor no encontrado con ID: " + requestDTO.getIdVendedor()));
            contrato.setVendedor(vendedorActualizado);
        } else {
            contrato.setVendedor(null);
        }

        // Sincronizar la comisión del vendedor con el cambio (nombre/%/montos)
        try {
            comisionVendedorService.sincronizarVendedorComision(contrato);
        } catch (Exception e) {
            log.warn("No se pudo sincronizar la comisión al editar contrato {}: {}", id, e.getMessage());
        }

        contrato.getClientes().clear();

        Contrato contratoActualizado = contratoRepository.saveAndFlush(contrato);

        if (requestDTO.getIdLotes() != null)
            requestDTO.getIdLotes().forEach(idLote -> registrarLoteEnContrato(contratoActualizado, idLote));

        asociarClientesAlContrato(contratoActualizado, resolverClientesConRol(requestDTO));
        return mapToContratoResponseDTO(contratoActualizado);
    }

    private void registrarLoteEnContrato(Contrato contrato, Integer idLote) {
        Lote lote = loteService.obtenerLotePorId(idLote);
        if (lote != null) {
            lote.setEstado(EstadoLote.Vendido);
            loteService.actualizarLote(lote);
            ContratoLote cl = new ContratoLote();
            cl.setId(new ContratoLoteId(contrato.getIdContrato(), idLote));
            cl.setContrato(contrato); cl.setLote(lote);
            contratoLoteService.guardar(cl);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> consultarImpactoEdicion(Integer idContrato) {
        Contrato contrato = contratoRepository.findById(idContrato)
            .orElseThrow(() -> new NegocioException("Contrato no encontrado con ID: " + idContrato));

        boolean tieneLetras = contrato.getLetrasCambio() != null
                           && !contrato.getLetrasCambio().isEmpty();

        List<?> pagos = pagoLetraRepository.findByLetraContratoIdContrato(idContrato);
        boolean tienePagos = !pagos.isEmpty();

        return Map.of(
            "tieneLetras",     tieneLetras,
            "tienePagos",      tienePagos,
            "cantidadLetras",  tieneLetras ? contrato.getLetrasCambio().size() : 0,
            "cantidadPagos",   pagos.size()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<ContratoResponseDTO> listarContratos() {
        // Dos queries separadas (clientes y lotes) para evitar el producto
        // cartesiano clientes × lotes (causa de OutOfMemory en Render).
        List<Contrato> contratos = combinarContratos(
                contratoRepository.findAllConClientes(),
                contratoRepository.findAllConLotes());
        if (contratos.isEmpty()) return List.of();

        // Batch-fetch vouchers de todos los pagos iniciales en 1 consulta
        List<Integer> pagoInicialIds = contratos.stream()
                .map(Contrato::getPagoInicial)
                .filter(Objects::nonNull)
                .map(PagoInicial::getIdPagoInicial)
                .collect(Collectors.toList());

        Map<Integer, List<String>> vouchersPorPagoInicial;
        if (!pagoInicialIds.isEmpty()) {
            List<Voucher> vouchers = voucherRepository
                    .findByTipoOrigenAndReferenciaIdIn("PAGO_INICIAL", pagoInicialIds);
            vouchersPorPagoInicial = vouchers.stream()
                    .collect(Collectors.groupingBy(
                            Voucher::getReferenciaId,
                            Collectors.mapping(Voucher::getUrl, Collectors.toList())));
        } else {
            vouchersPorPagoInicial = Map.of();
        }

        return contratos.stream()
                .map(c -> mapToContratoResponseDTO(c, vouchersPorPagoInicial))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ContratoListItemDTO> listarContratosResumen() {
        List<Contrato> contratos = combinarContratos(
                contratoRepository.findAllResumenConClientes(),
                contratoRepository.findAllResumenConLotes());
        if (contratos.isEmpty()) return List.of();

        return contratos.stream()
                .map(this::mapToContratoListItemDTO)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ContratoListItemDTO> listarContratosResumenPaginado(Pageable pageable) {
        Page<Contrato> contratoPage = contratoRepository.findAllResumenPaginado(pageable);
        List<ContratoListItemDTO> dtos = contratoPage.getContent().stream()
                .map(this::mapToContratoListItemDTO)
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, pageable, contratoPage.getTotalElements());
    }

    private ContratoListItemDTO mapToContratoListItemDTO(Contrato contrato) {
        ContratoListItemDTO dto = new ContratoListItemDTO();
        dto.setIdContrato(contrato.getIdContrato());
        dto.setFechaContrato(contrato.getFechaContrato());
        dto.setTipoContrato(contrato.getTipoContrato());
        dto.setEstadoContrato(contrato.getEstadoContrato());
        dto.setMontoTotal(contrato.getMontoTotal());
        dto.setInicial(contrato.getInicial());
        dto.setSaldo(contrato.getSaldo());
        dto.setCantidadLetras(contrato.getCantidadLetras());
        dto.setMoneda(contrato.getMoneda());

        dto.setClientes(contrato.getClientes().stream()
                .map(cc -> {
                    Cliente c = cc.getCliente();
                    return new ContratoListItemDTO.ClienteSimpleDTO(
                            c.getNombre(), c.getApellidos(), c.getNumDoc(),
                            cc.getTipoPropietario() != null ? cc.getTipoPropietario().name() : null);
                })
                .collect(Collectors.toList()));

        dto.setLotes(contrato.getLotes().stream()
                .map(cl -> {
                    Lote l = cl.getLote();
                    return new ContratoListItemDTO.LoteSimpleDTO(
                            l.getManzana(), l.getNumeroLote(),
                            l.getPrograma() != null ? l.getPrograma().getNombrePrograma() : null);
                })
                .collect(Collectors.toList()));

        dto.setTieneLetras(contrato.getLetrasCambio() != null && !contrato.getLetrasCambio().isEmpty());

        return dto;
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(key = "#idContrato")
    public ContratoResponseDTO buscarPorId(Integer idContrato) {
        Contrato contrato = contratoRepository.findByIdConTodo(idContrato);
        if (contrato == null) return null;
        return mapToContratoResponseDTO(contrato);
    }

    @Override
    @Transactional(readOnly = true)
    public ContratoResponseDTO buscarPorProgramaManzanaLote(Integer idPrograma, String manzana, String numeroLote) {
        Contrato contrato = contratoRepository.findByProgramaManzanaLote(idPrograma, manzana, numeroLote)
                .orElseThrow(() -> new NegocioException(
                    "No se encontró un contrato para el lote: Programa " + idPrograma +
                    ", Manzana " + manzana + ", Lote " + numeroLote));
        return mapToContratoResponseDTO(contrato);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ContratoResponseDTO> buscarPorNombreCliente(String termino) {
        // Excluye estados terminales: un contrato renunciado, transferido, resuelto
        // o cancelado ya no es cobrable y no debe figurar en el apartado de pagos.
        List<EstadoContrato> estadosExcluidos = List.of(
            EstadoContrato.RENUNCIA, EstadoContrato.TRANSFERIDO,
            EstadoContrato.RESUELTO, EstadoContrato.CANCELADO);
        return contratoRepository.findByClienteNombreContaining(termino)
                .stream()
                .filter(c -> !estadosExcluidos.contains(c.getEstadoContrato()))
                .map(this::mapToContratoResponseDTO)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ContratoListItemDTO> buscarPorNombreClienteResumen(String termino) {
        return contratoRepository.findByClienteNombreContaining(termino)
                .stream()
                .map(this::mapToContratoListItemDTO)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "contratos", allEntries = true),
            @CacheEvict(value = "lotes", allEntries = true) })
    public void eliminarContrato(Integer idContrato) {
        Contrato contrato = contratoRepository.findByIdConTodo(idContrato);
        if (contrato == null) throw new NegocioException("No se encontro el contrato con ID: " + idContrato);

        // ── 1. Reunir pagos, moras y comprobantes del contrato ──────────────────
        PagoInicial pagoInicial = contrato.getPagoInicial();

        List<LetraCambio> letras = contrato.getLetrasCambio() != null
                ? contrato.getLetrasCambio() : List.of();

        List<PagoLetras> pagosLetras = new ArrayList<>();
        for (LetraCambio letra : letras) {
            if (letra.getPagos() != null) pagosLetras.addAll(letra.getPagos());
        }

        List<MoraLetra> moras = new ArrayList<>();
        for (LetraCambio letra : letras) {
            moras.addAll(moraRepository.findByLetraIdLetra(letra.getIdLetra()));
        }

        List<PagoMora> pagosMora = new ArrayList<>();
        for (MoraLetra mora : moras) {
            if (mora.getPagos() != null) pagosMora.addAll(mora.getPagos());
        }

        List<Comprobante> comprobantes = new ArrayList<>();
        if (pagoInicial != null) agregarComprobante(comprobantes, pagoInicial.getComprobante());
        for (PagoLetras p : pagosLetras) agregarComprobante(comprobantes, p.getComprobante());
        for (PagoMora pm : pagosMora) agregarComprobante(comprobantes, pm.getComprobante());

        // ── 2. Bloquear si hay comprobantes electrónicos emitidos a SUNAT ───────
        List<Comprobante> comprobantesSunat = comprobantes.stream()
                .filter(this::esComprobanteSunat)
                .toList();
        if (!comprobantesSunat.isEmpty()) {
            String numeros = comprobantesSunat.stream()
                    .map(c -> c.getNumeroCompleto() != null ? c.getNumeroCompleto() : "?")
                    .distinct()
                    .collect(Collectors.joining(", "));
            throw new NegocioException(
                "No se puede eliminar el contrato: tiene comprobantes electrónicos emitidos a SUNAT ("
                + numeros + "). Anúlelos primero con nota de crédito.");
        }

        // ── 3. Liberar lotes y separación ───────────────────────────────────────
        if (contrato.getLotes() != null && !contrato.getLotes().isEmpty()) {
            for (ContratoLote contratoLote : contrato.getLotes()) {
                Lote lote = contratoLote.getLote();
                if (lote != null) { lote.setEstado(EstadoLote.Disponible); loteService.actualizarLote(lote); }
            }
        }
        if (contrato.getSeparacion() != null) {
            Separacion sep = contrato.getSeparacion();
            sep.setEstado(EstadoSeparacion.FINALIZADO);
            separacionService.actualizarSeparacion(sep);
        }

        List<PagoInscripcionComprobante> inscripciones =
                pagoInscripcionComprobanteRepository.findByContratoId(idContrato);

        // ── 4. Eliminar moras (desbloquea la FK mora_letra → pago_letra) ────────
        for (MoraLetra mora : moras) {
            mora.setPagoLetra(null);
            moraRepository.delete(mora);
        }

        // ── 5. Eliminar pago inicial e inscripciones ────────────────────────────
        if (pagoInicial != null) {
            contrato.setPagoInicial(null);
            pagoInicialRepository.delete(pagoInicial);
        }

        if (!inscripciones.isEmpty()) {
            pagoInscripcionComprobanteRepository.deleteAll(inscripciones);
        }

        // ── 5b. Eliminar pagos y comisiones de vendedor (FK → contrato) ─────────
        // Contrato.comisiones y ComisionVendedor.pagos también tienen cascade = ALL,
        // pero aquí se borran de forma explícita para garantizar el ORDEN: los pagos
        // de comisión referencian letras (id_letra) que recién se eliminan en el paso 6.
        List<ComisionVendedor> comisiones = comisionRepository.findAllByContratoIdContrato(idContrato);
        if (!comisiones.isEmpty()) {
            List<Integer> idsComisiones = comisiones.stream()
                    .map(ComisionVendedor::getIdComision)
                    .toList();
            List<PagoComisionVendedor> pagosComision =
                    pagoComisionRepository.findByComisionIdComisionIn(idsComisiones);
            if (!pagosComision.isEmpty()) {
                pagoComisionRepository.deleteAll(pagosComision);
            }
            comisionRepository.deleteAll(comisiones);
            log.info("Comisiones de vendedor eliminadas con el contrato {}: {} comisión(es), {} pago(s)",
                    idContrato, comisiones.size(), pagosComision.size());
        }

        // ── 6. Eliminar el contrato (cascada: letras → pagos) ───────────────────
        contratoRepository.delete(contrato);

        // ── 7. Eliminar comprobantes internos (recibos, no SUNAT) ───────────────
        for (Comprobante comp : comprobantes) {
            if (esComprobanteSunat(comp)) continue;
            try {
                comprobanteService.eliminarComprobante(comp.getIdComprobante());
            } catch (Exception e) {
                log.warn("No se pudo eliminar el comprobante {} (referenciado por otra entidad): {}",
                        comp.getNumeroCompleto(), e.getMessage());
            }
        }
    }

    private boolean esComprobanteSunat(Comprobante comp) {
        return comp != null && comp.getHashCdr() != null && !comp.getHashCdr().isBlank();
    }

    private void agregarComprobante(List<Comprobante> lista, Comprobante comp) {
        if (comp == null) return;
        for (Comprobante existente : lista) {
            if (existente.getIdComprobante().equals(comp.getIdComprobante())) return;
        }
        lista.add(comp);
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] generarPdf(Integer idContrato) {
        Contrato contrato = contratoRepository.findByIdConTodo(idContrato);
        if (contrato == null) throw new NegocioException("No se encontro el contrato con ID: " + idContrato);
        ContratoResponseDTO dto = this.mapToContratoResponseDTO(contrato);
        LetraCambio primeraLetra = letraCambioRepository
                .findFirstByContratoIdContratoOrderByNumeroLetraAsc(idContrato).orElse(null);

        // Fecha de pago de la última letra PAGADA (para el Certificado de Cancelación
        // de contratos financiados CANCELADOS). Si no hay, se usa la del contrato.
        java.time.LocalDate fechaCancelacion = resolverFechaCancelacion(contrato);

        String nombrePrograma = (dto.getLotes() != null && !dto.getLotes().isEmpty())
                ? dto.getLotes().get(0).getNombrePrograma()
                : "";
        String nombreProgUp = (nombrePrograma != null) ? nombrePrograma.toUpperCase() : "";

        EmpresaMarca marcaActiva = EmpresaMarca.resolver(empresaService.obtenerActiva());
        boolean esMerruic = marcaActiva == EmpresaMarca.MERRUIC;
        boolean esVma = marcaActiva == EmpresaMarca.VMA;
        boolean esFinanciado = dto.getTipoContrato() == com.Inmobiliaria.demo.enums.TipoContrato.FINANCIADO
                || (dto.getLetras() != null && !dto.getLetras().isEmpty());

        // Obtener ID del programa del primer lote
        Integer idPrograma = (dto.getLotes() != null && !dto.getLotes().isEmpty())
                ? dto.getLotes().get(0).getIdPrograma()
                : null;

        // Plantilla FLORIDA (cualquier RUC): FINANCIADO o CONTADO + programas Florida
        boolean esFlorida = !esVma && idPrograma != null
                && (idPrograma == 4 || idPrograma == 30006 || idPrograma == 60006);
        if (esFlorida && esFinanciado) {
            return ContratoFloridaPdf.generarContratoFlorida(dto, primeraLetra);
        }
        if (esFlorida && !esFinanciado) {
            return ContratoContadoFloridaPdf.generarContratoContadoFlorida(dto);
        }

        // Plantilla NAPOLE (MERRUIC): solo FINANCIADO + programa NAPOLE
        if (esMerruic && esFinanciado && nombreProgUp.contains("NAPOLE")) {
            return ContratoNapolePdfMerruic.generarContratoNapole(dto, primeraLetra);
        }
        // Plantilla VILLA REAL II (MERRUIC): FINANCIADO + programa VILLA REAL II
        if (esMerruic && esFinanciado && nombreProgUp.contains("VILLA REAL II")) {
            return ContratoVillaRealIIMerruic.generarContratoVillaRealII(dto, primeraLetra);
        }
        // Plantilla VILLA REAL II CONTADO (MERRUIC): CONTADO + programa VILLA REAL II
        if (esMerruic && !esFinanciado && nombreProgUp.contains("VILLA REAL II")) {
            return ContratoVillaRealIIContadoMerruic.generarContratoVillaRealIIContado(dto);
        }
        // Plantilla PALMAS DE MALLORCA (MERRUIC): solo FINANCIADO + programa PALMAS DE MALLORCA
        if (esMerruic && esFinanciado && nombreProgUp.contains("PALMAS DE MALLORCA")) {
            return ContratoPalmasDeMallorcaPdfMerruic.generarContratoPalmasDeMallorca(dto, primeraLetra);
        }
        // Plantilla VMA (pendiente de plantillas legales): proyecto Programa de Vivienda Los Aries
        if (esVma && nombreProgUp.contains("LOS ARIES")) {
            throw new NegocioException(
                    "La plantilla de contrato VMA para el proyecto \"" + nombrePrograma
                    + "\" aún no está registrada. Por favor, comuníquese con su proveedor.");
        }
        // No existe plantilla para este programa / tipo de contrato
        throw new NegocioException(
                "No existe plantilla de contrato para el programa \"" + nombrePrograma
                + "\" y tipo " + dto.getTipoContrato()
                + ". Por favor, comuníquese con su proveedor para registrar la plantilla."
        );
    }

    /**
     * Resuelve la fecha de cancelación de un contrato financiado: la fecha de pago
     * de la última letra PAGADA (la de mayor número con estado PAGADO). Se usa en el
     * Certificado de Cancelación del PDF. Si el contrato no está cancelado o no hay
     * pago registrado, devuelve null (el PDF usará la fecha del contrato).
     */
    private java.time.LocalDate resolverFechaCancelacion(Contrato contrato) {
        if (contrato == null
                || contrato.getTipoContrato() != com.Inmobiliaria.demo.enums.TipoContrato.FINANCIADO
                || contrato.getEstadoContrato() != EstadoContrato.CANCELADO) {
            return null;
        }
        // Obtiene las letras con sus pagos (evita LazyInitializationException).
        java.util.List<LetraCambio> letrasConPagos =
                letraCambioRepository.findByContratoIdContratoConPagos(contrato.getIdContrato());
        if (letrasConPagos == null || letrasConPagos.isEmpty()) return null;

        // Última letra PAGADA = la de mayor número en estado PAGADO.
        return letrasConPagos.stream()
                .filter(l -> l.getEstadoLetra() == EstadoLetra.PAGADO)
                .max(Comparator.comparingInt(l -> extraerNumeroLetra(l.getNumeroLetra())))
                .flatMap(l -> l.getPagos() != null ? l.getPagos().stream()
                        .filter(p -> p.getFechaPago() != null)
                        .map(com.Inmobiliaria.demo.entity.PagoLetras::getFechaPago)
                        .max(Comparator.naturalOrder())
                        .map(LocalDateTime::toLocalDate) : java.util.Optional.empty())
                .orElse(null);
    }

    /** Extrae el número de una letra "19/120" → 19. */
    private int extraerNumeroLetra(String numeroLetra) {
        if (numeroLetra == null || numeroLetra.isBlank()) return 0;
        String parte = numeroLetra.contains("/")
                ? numeroLetra.split("/")[0].trim()
                : numeroLetra.trim();
        try { return Integer.parseInt(parte); }
        catch (NumberFormatException e) { return 0; }
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "contratos", allEntries = true),
            @CacheEvict(value = "lotes", allEntries = true) })
    public ContratoResponseDTO cambiarEstado(Integer idContrato, String nuevoEstadoStr) {
        Contrato contrato = contratoRepository.findById(idContrato)
            .orElseThrow(() -> new NegocioException("Contrato no encontrado con ID: " + idContrato));

        EstadoContrato estadoActual = contrato.getEstadoContrato();
        if (estadoActual == null) estadoActual = EstadoContrato.ACTIVO;

        EstadoContrato nuevoEstado;
        try {
            nuevoEstado = EstadoContrato.valueOf(nuevoEstadoStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new NegocioException("Estado inválido: " + nuevoEstadoStr);
        }

        validarTransicion(estadoActual, nuevoEstado);
        contrato.setEstadoContrato(nuevoEstado);

        if (nuevoEstado == EstadoContrato.RESUELTO) {
            contrato.getLotes().forEach(cl -> cl.getLote().setEstado(EstadoLote.Disponible));
            comisionVendedorService.anularComisionSiExiste(idContrato);
        }

        return mapToContratoResponseDTO(contratoRepository.save(contrato));
    }

    private void validarTransicion(EstadoContrato actual, EstadoContrato nuevo) {
        boolean valida = switch (actual) {
            case MORA           -> nuevo == EstadoContrato.CARTA_NOTARIAL;
            case CARTA_NOTARIAL -> nuevo == EstadoContrato.EN_RESOLUCION || nuevo == EstadoContrato.ACTIVO;
            case EN_RESOLUCION  -> nuevo == EstadoContrato.RESUELTO;
            case ACTIVO, RESUELTO, CANCELADO, RENUNCIA, TRANSFERIDO -> false;
        };
        if (!valida) throw new NegocioException("Transición no permitida: " + actual + " → " + nuevo);
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "contratos", allEntries = true),
            @CacheEvict(value = "lotes", allEntries = true) })
    public ContratoResponseDTO registrarRenuncia(Integer idContrato) {
        Contrato contrato = contratoRepository.findById(idContrato)
            .orElseThrow(() -> new NegocioException("Contrato no encontrado: " + idContrato));

        EstadoContrato estado = contrato.getEstadoContrato();
        if (estado != EstadoContrato.ACTIVO && estado != EstadoContrato.MORA)
            throw new NegocioException("Solo se puede registrar renuncia desde estado ACTIVO o MORA. Estado actual: " + estado);

        contrato.setEstadoContrato(EstadoContrato.RENUNCIA);
        contrato.getLotes().forEach(cl -> cl.getLote().setEstado(EstadoLote.Disponible));
        // El cliente renunció: TODAS las letras pasan a ANULADO (pagadas, pendientes,
        // parciales y vencidas). El contrato deja de ser cobrable: el lote vuelve a
        // Disponible y el cliente ya no es dueño.
        contrato.getLetrasCambio().forEach(l -> l.setEstadoLetra(EstadoLetra.ANULADO));

        // La comisión del vendedor se cancela: el cliente renunció y ya no hay
        // pagos mensuales habilitados.
        comisionVendedorService.anularComisionSiExiste(idContrato);

        return mapToContratoResponseDTO(contratoRepository.save(contrato));
    }

    @Override
    @Transactional
    @CacheEvict(allEntries = true)
    public TransferenciaResponseDTO registrarTransferencia(Integer idContrato) {
        Contrato contrato = contratoRepository.findById(idContrato)
            .orElseThrow(() -> new NegocioException("Contrato no encontrado: " + idContrato));

        EstadoContrato estado = contrato.getEstadoContrato();
        if (estado != EstadoContrato.ACTIVO && estado != EstadoContrato.MORA)
            throw new NegocioException("Solo se puede transferir desde estado ACTIVO o MORA. Estado actual: " + estado);

        java.math.BigDecimal montoPagado = contrato.getLetrasCambio().stream()
            .filter(l -> l.getEstadoLetra() == EstadoLetra.PAGADO)
            .map(LetraCambio::getImporte)
            .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

        long letrasRestantes = contrato.getLetrasCambio().stream()
            .filter(l -> l.getEstadoLetra() == EstadoLetra.PENDIENTE || l.getEstadoLetra() == EstadoLetra.VENCIDO)
            .count();

        java.math.BigDecimal saldoPendiente = contrato.getMontoTotal().subtract(montoPagado);
        contrato.setEstadoContrato(EstadoContrato.TRANSFERIDO);
        contratoRepository.save(contrato);

        List<Integer> idLotes = contrato.getLotes().stream()
            .map(cl -> cl.getLote().getIdLote()).collect(Collectors.toList());

        List<LoteResponseDTO> lotesDto = contrato.getLotes().stream().map(cl -> {
            Lote l = cl.getLote();
            return new LoteResponseDTO(l.getIdLote(), l.getManzana(), l.getNumeroLote(), l.getArea(),
                l.getLargo1(), l.getLargo2(), l.getAncho1(), l.getAncho2(),
                l.getPrecioM2(),
                l.getColindanteNorte(), l.getColindanteSur(), l.getColindanteEste(),
                l.getColindanteOeste(), l.getPrograma().getNombrePrograma(),
                l.getPrograma().getIdPrograma(), l.getEstado().name());
        }).collect(Collectors.toList());

        Integer idVendedor = contrato.getVendedor() != null ? contrato.getVendedor().getIdVendedor() : null;
        String nombreVendedor = contrato.getVendedor() != null
            ? contrato.getVendedor().getNombre() + " " + contrato.getVendedor().getApellidos() : "";

        String resumen = String.format(
            "Contrato #%d transferido. Pagado: S/ %.2f → sugerido como inicial. Saldo: S/ %.2f a dividir en %d letras restantes.",
            idContrato, montoPagado, saldoPendiente, letrasRestantes);

        return new TransferenciaResponseDTO(idContrato, lotesDto, idLotes, idVendedor, nombreVendedor,
            contrato.getMontoTotal(), montoPagado, saldoPendiente, (int) letrasRestantes,
            contrato.getCantidadLetras(), resumen);
    }

    // ── Upload voucher de la inicial ───────────────────────────────────────────

    @Override
    @Transactional
    @CacheEvict(allEntries = true)
    public ContratoResponseDTO subirVoucherInicial(Integer idContrato, MultipartFile voucher) {
        Contrato contrato = contratoRepository.findById(idContrato)
                .orElseThrow(() -> new NegocioException("Contrato no encontrado: " + idContrato));

        PagoInicial pago = contrato.getPagoInicial();
        if (pago == null)
            throw new NegocioException("El contrato #" + idContrato + " no tiene un pago de inicial registrado.");

        try {
            String publicId = "inicial-" + idContrato + "-" + System.currentTimeMillis();
            Map<?, ?> params = ObjectUtils.asMap(
                "folder",    "vouchers/contrato-" + idContrato,
                "public_id", publicId
            );
            Map<?, ?> result = cloudinary.uploader().upload(voucher.getBytes(), params);
            String url = result.get("secure_url").toString();
            Voucher v = new Voucher();
            v.setTipoOrigen("PAGO_INICIAL");
            v.setReferenciaId(pago.getIdPagoInicial());
            v.setUrl(url);
            voucherRepository.save(v);
        } catch (Exception e) {
            throw new NegocioException("Error al subir voucher de la inicial: " + e.getMessage());
        }
        return mapToContratoResponseDTO(contratoRepository.save(contrato));
    }

    // ── Mapeo a DTO ────────────────────────────────────────────────────────────

    private ContratoResponseDTO mapToContratoResponseDTO(Contrato contrato) {
        return mapToContratoResponseDTO(contrato, Map.of());
    }

    private ContratoResponseDTO mapToContratoResponseDTO(
            Contrato contrato, Map<Integer, List<String>> vouchersPorPagoInicial) {
        if (contrato == null) return null;

        ContratoResponseDTO dto = modelMapper.map(contrato, ContratoResponseDTO.class);

        if (contrato.getVendedor() != null) {
            Vendedor v = contrato.getVendedor();
            dto.setVendedor(new VendedorResponseDTO(
                v.getIdVendedor(), v.getNombre(), v.getApellidos(), v.getDni(), v.getCelular()));
        }

        if (contrato.getClientes() != null) {
            dto.setClientes(contrato.getClientes().stream().map(cc -> {
                Cliente c = cc.getCliente();
                Distrito d = c.getDistrito();
                DistritoDTO distritoDTO = d != null ? new DistritoDTO(
                    d.getIdDistrito(), d.getNombre(), d.getCodigoUbigeo(), d.getProvincia(), d.getDepartamento()
                ) : null;
                ClienteResponseDTO cr = new ClienteResponseDTO(
                        c.getIdCliente(), c.getNombre(), c.getApellidos(),
                        c.getEstadoCivil(), c.getNumDoc(), c.getDireccion(), c.getCelular(),
                        c.getTelefono(), c.getEmail(),
                        distritoDTO, c.getGenero(),
                        c.getTipoCliente(),
                        c.getNacionalidad(),
                        c.getEstado(),
                        c.getFechaRegistro(),
                        cc.getTipoPropietario()
                    );
                return cr;
            }).collect(Collectors.toList()));
        }

        if (contrato.getLotes() != null) {
            dto.setLotes(contrato.getLotes().stream().map(cl -> {
                Lote l = cl.getLote();
                return new LoteResponseDTO(l.getIdLote(), l.getManzana(), l.getNumeroLote(),
                    l.getArea(), l.getLargo1(), l.getLargo2(), l.getAncho1(), l.getAncho2(),
                    l.getPrecioM2(),
                    l.getColindanteNorte(), l.getColindanteSur(), l.getColindanteEste(),
                    l.getColindanteOeste(), l.getPrograma().getNombrePrograma(),
                    l.getPrograma().getIdPrograma(), l.getEstado().name());
            }).collect(Collectors.toList()));
        }

        if (contrato.getLetrasCambio() != null) {
            dto.setLetras(contrato.getLetrasCambio().stream()
                .sorted(Comparator.comparing(l -> Integer.parseInt(l.getNumeroLetra().split("/")[0])))
                .map(letra -> new LetraResponseDTO(letra.getNumeroLetra(), letra.getFechaVencimiento(),
                    letra.getImporte(), letra.getImporteLetras()))
                .collect(Collectors.toList()));
        }

        // ── Comprobante de la inicial (compatibilidad) ─────────────────────────
        if (contrato.getComprobanteInicial() != null) {
            Comprobante ci = contrato.getComprobanteInicial();
            dto.setIdComprobanteInicial(ci.getIdComprobante());
            dto.setTipoComprobanteInicial(ci.getTipoComprobante());
            dto.setNumeroComprobanteInicial(ci.getNumeroCompleto());
        }

        // ── Datos completos del pago de la inicial ─────────────────────────────
        if (contrato.getPagoInicial() != null) {
            PagoInicial pi = contrato.getPagoInicial();
            PagoInicialResponseDTO piDto = new PagoInicialResponseDTO();
            piDto.setIdPagoInicial(pi.getIdPagoInicial());
            piDto.setImportePagado(pi.getImportePagado());
            piDto.setFechaPago(pi.getFechaPago() != null ? pi.getFechaPago().toLocalDate() : null);
            piDto.setMedioPago(pi.getMedioPago());
            piDto.setNumeroOperacion(pi.getNumeroOperacion());
            piDto.setObservaciones(pi.getObservaciones());
            List<String> urlsVoucher = vouchersPorPagoInicial
                    .getOrDefault(pi.getIdPagoInicial(), List.of());
            piDto.setUrlsVoucher(urlsVoucher);
            if (pi.getComprobante() != null) {
                piDto.setIdComprobante(pi.getComprobante().getIdComprobante());
                piDto.setTipoComprobante(pi.getComprobante().getTipoComprobante());
                piDto.setNumeroComprobante(pi.getComprobante().getNumeroCompleto());
            }
            dto.setPagoInicial(piDto);
        }

        return dto;
    }

    private void notificarAdminPagoInicial(PagoInicial pago) {
        if (pago.getFechaPago() == null || !pago.getFechaPago().toLocalDate().equals(LocalDate.now())) return;
        try {
            var contrato = pago.getContrato();
            Moneda moneda = contrato.getMoneda() != null ? contrato.getMoneda() : Moneda.USD;

            String clienteNombre = "-";
            try {
                var clientesCC = contratoClienteRepository
                        .findByContratoIdContratoInOrderByOrdenAsc(List.of(contrato.getIdContrato()));
                if (clientesCC != null && !clientesCC.isEmpty()) {
                    var c = clientesCC.get(0).getCliente();
                    clienteNombre = c.getNombre() + " " + c.getApellidos();
                }
            } catch (Exception ex) {
                log.warn("No se pudo obtener cliente del contrato {}: {}", contrato.getIdContrato(), ex.getMessage());
            }

            String detalle = "Pago inicial / cuota del contrato";

            String loteInfo = "";
            if (contrato.getLotes() != null && !contrato.getLotes().isEmpty()) {
                var lote = contrato.getLotes().iterator().next().getLote();
                if (lote != null) {
                    loteInfo = " Mz. " + lote.getManzana() + " Lt. " + lote.getNumeroLote();
                    if (lote.getPrograma() != null) {
                        loteInfo += " del Programa: " + lote.getPrograma().getNombrePrograma();
                    }
                }
            }
            detalle += loteInfo;

            String medioPago = pago.getMedioPago() != null ? pago.getMedioPago().name() : "-";
            notificacionAdminEmailService.notificarPagoInicial(detalle, clienteNombre, pago.getImportePagado(), moneda, medioPago,
                    pago.getFechaPago(), pago.getFechaOperacion(), pago.getIdPagoInicial());
        } catch (Exception e) {
            log.warn("No se pudo enviar notificacion admin para pago inicial ID {}: {}", pago.getIdPagoInicial(), e.getMessage());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public LotesVendidosResponseDTO listarLotesVendidos(Integer idVendedor) {
        // Dos queries separadas para evitar el producto cartesiano clientes × lotes
        // (causa de OutOfMemory en Render). Luego se combinan por id de contrato.
        List<Contrato> conClientes = contratoRepository.findLotesVendidosConClientes(idVendedor);
        List<Contrato> conLotes    = contratoRepository.findLotesVendidosConLotes(idVendedor);

        Map<Integer, Contrato> contratosMap = new LinkedHashMap<>();
        for (Contrato c : conClientes) contratosMap.put(c.getIdContrato(), c);
        for (Contrato c : conLotes) {
            contratosMap.putIfAbsent(c.getIdContrato(), c);
        }
        List<Contrato> contratos = new ArrayList<>(contratosMap.values());

        // Agrupar por programa. Como un contrato puede tener varios lotes, cada
        // lote del contrato lleva el monto_total completo (no se divide).
        LinkedHashMap<String, List<LotesVendidosResponseDTO.LoteVendidoDTO>> porPrograma = new LinkedHashMap<>();

        for (Contrato c : contratos) {
            String vendedorNombre = c.getVendedor() != null
                    ? c.getVendedor().getNombre() + " " + c.getVendedor().getApellidos() : "";
            Integer idVendedorLote = c.getVendedor() != null ? c.getVendedor().getIdVendedor() : null;
            String clienteNombre = resolverPrimerCliente(c);

            if (c.getLotes() != null) {
                for (ContratoLote cl : c.getLotes()) {
                    if (cl.getLote() == null) continue;
                    String programa = cl.getLote().getPrograma() != null
                            ? cl.getLote().getPrograma().getNombrePrograma() : "SIN PROGRAMA";

                    LotesVendidosResponseDTO.LoteVendidoDTO lote = LotesVendidosResponseDTO.LoteVendidoDTO.builder()
                            .manzana(cl.getLote().getManzana())
                            .numeroLote(cl.getLote().getNumeroLote())
                            .area(cl.getLote().getArea())
                            .costoVenta(c.getMontoTotal())
                            .cliente(clienteNombre)
                            .vendedor(vendedorNombre)
                            .idVendedor(idVendedorLote)
                            .fechaContrato(c.getFechaContrato())
                            .estadoContrato(c.getEstadoContrato() != null ? c.getEstadoContrato().name() : null)
                            .idContrato(c.getIdContrato())
                            .build();

                    porPrograma.computeIfAbsent(programa, k -> new ArrayList<>()).add(lote);
                }
            }
        }

        List<LotesVendidosResponseDTO.ProgramaDTO> programas = new ArrayList<>();
        long totalLotes = 0;
        BigDecimal totalGeneral = BigDecimal.ZERO;

        for (Map.Entry<String, List<LotesVendidosResponseDTO.LoteVendidoDTO>> entry : porPrograma.entrySet()) {
            BigDecimal totalPrograma = entry.getValue().stream()
                    .map(LotesVendidosResponseDTO.LoteVendidoDTO::getCostoVenta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            totalGeneral = totalGeneral.add(totalPrograma);
            totalLotes += entry.getValue().size();
            programas.add(LotesVendidosResponseDTO.ProgramaDTO.builder()
                    .nombrePrograma(entry.getKey())
                    .lotes(entry.getValue())
                    .totalPrograma(totalPrograma)
                    .cantidadLotes(entry.getValue().size())
                    .build());
        }

        return LotesVendidosResponseDTO.builder()
                .programas(programas)
                .totalGeneral(totalGeneral)
                .cantidadLotes(totalLotes)
                .build();
    }

    private String resolverPrimerCliente(Contrato c) {
        if (c.getClientes() != null && !c.getClientes().isEmpty()) {
            ContratoCliente cc = c.getClientes().iterator().next();
            if (cc.getCliente() != null) {
                return cc.getCliente().getNombre() + " " + cc.getCliente().getApellidos();
            }
        }
        return "";
    }

    /**
     * Combina dos consultas de contratos (una con clientes, otra con lotes) en una
     * sola lista, manteniendo clientes y lotes en cada contrato. Evita el producto
     * cartesiano clientes × lotes de una query única con múltiples JOIN FETCH.
     */
    private List<Contrato> combinarContratos(List<Contrato> conClientes, List<Contrato> conLotes) {
        Map<Integer, Contrato> mapa = new LinkedHashMap<>();
        for (Contrato c : conClientes) mapa.put(c.getIdContrato(), c);
        for (Contrato c : conLotes) {
            Contrato existente = mapa.get(c.getIdContrato());
            if (existente != null) {
                existente.setLotes(c.getLotes());
            } else {
                mapa.put(c.getIdContrato(), c);
            }
        }
        return new ArrayList<>(mapa.values());
    }

    // ── Lista de contratos por programa y estado (para reporte) ───────────────

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<com.Inmobiliaria.demo.dto.ListaContratoDTO> listarContratosPorProgramaYEstado(
            Integer idPrograma, List<String> estados) {

        List<Contrato> contratos = contratoRepository.findAllConLotesYClientes();

        // Filtrar por programa si se especifica
        if (idPrograma != null) {
            contratos = contratos.stream()
                    .filter(c -> c.getLotes() != null && c.getLotes().stream()
                            .anyMatch(cl -> cl.getLote() != null
                                    && cl.getLote().getPrograma() != null
                                    && idPrograma.equals(cl.getLote().getPrograma().getIdPrograma())))
                    .toList();
        }

        // Filtrar por estados si se especifica
        if (estados != null && !estados.isEmpty()) {
            List<com.Inmobiliaria.demo.enums.EstadoContrato> estadosEnum = estados.stream()
                    .map(e -> {
                        try {
                            return com.Inmobiliaria.demo.enums.EstadoContrato.valueOf(e);
                        } catch (Exception ex) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
            contratos = contratos.stream()
                    .filter(c -> c.getEstadoContrato() != null && estadosEnum.contains(c.getEstadoContrato()))
                    .toList();
        }

        // Convertir a DTO
        List<com.Inmobiliaria.demo.dto.ListaContratoDTO> resultado = new ArrayList<>();
        for (Contrato c : contratos) {
            com.Inmobiliaria.demo.dto.ListaContratoDTO dto = new com.Inmobiliaria.demo.dto.ListaContratoDTO();
            dto.setIdContrato(c.getIdContrato());
            dto.setEstadoContrato(c.getEstadoContrato() != null ? c.getEstadoContrato().name() : "");

            // Clientes (ordenados por orden)
            java.util.List<com.Inmobiliaria.demo.entity.ContratoCliente> clientes =
                    c.getClientes() != null ? new java.util.ArrayList<>(c.getClientes()) : java.util.Collections.emptyList();
            if (clientes != null) {
                clientes.sort(java.util.Comparator.comparingInt(
                        cc -> cc.getOrden() != null ? cc.getOrden() : 0));
                if (clientes.size() > 0 && clientes.get(0).getCliente() != null) {
                    com.Inmobiliaria.demo.entity.Cliente cl1 = clientes.get(0).getCliente();
                    dto.setNombreCliente1((cl1.getNombre() + " " + (cl1.getApellidos() != null ? cl1.getApellidos() : "")).trim());
                    dto.setCelular1(cl1.getCelular());
                }
                if (clientes.size() > 1 && clientes.get(1).getCliente() != null) {
                    com.Inmobiliaria.demo.entity.Cliente cl2 = clientes.get(1).getCliente();
                    dto.setNombreCliente2((cl2.getNombre() + " " + (cl2.getApellidos() != null ? cl2.getApellidos() : "")).trim());
                    dto.setCelular2(cl2.getCelular());
                }
            }

            // Lotes (ordenados por manzana, luego numero)
            java.util.List<com.Inmobiliaria.demo.entity.ContratoLote> lotes =
                    c.getLotes() != null ? new java.util.ArrayList<>(c.getLotes()) : java.util.Collections.emptyList();
            if (lotes != null && !lotes.isEmpty()) {
                lotes.sort(java.util.Comparator
                        .comparing((com.Inmobiliaria.demo.entity.ContratoLote cl) ->
                                cl.getLote() != null ? cl.getLote().getManzana() : "",
                                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                        .thenComparing(cl ->
                                cl.getLote() != null ? cl.getLote().getNumeroLote() : "",
                                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));

                com.Inmobiliaria.demo.entity.ContratoLote primerLote = lotes.get(0);
                if (primerLote.getLote() != null) {
                    dto.setManzana(primerLote.getLote().getManzana());
                    dto.setNumeroLote(primerLote.getLote().getNumeroLote());
                    dto.setArea(primerLote.getLote().getArea());
                    if (primerLote.getLote().getPrograma() != null) {
                        dto.setNombrePrograma(primerLote.getLote().getPrograma().getNombrePrograma());
                        dto.setIdPrograma(primerLote.getLote().getPrograma().getIdPrograma());
                    }
                }

                if (lotes.size() > 1) {
                    com.Inmobiliaria.demo.entity.ContratoLote segundoLote = lotes.get(1);
                    if (segundoLote.getLote() != null) {
                        // Si manzanas diferentes, mostrar ambas
                        String mz1 = primerLote.getLote() != null ? primerLote.getLote().getManzana() : "";
                        String mz2 = segundoLote.getLote().getManzana();
                        if (!mz1.equalsIgnoreCase(mz2)) {
                            dto.setManzana2(segundoLote.getLote().getManzana());
                        }
                        dto.setNumeroLote2(segundoLote.getLote().getNumeroLote());
                        dto.setArea2(segundoLote.getLote().getArea());
                    }
                }

                // Area total
                java.math.BigDecimal areaTotal = java.math.BigDecimal.ZERO;
                for (com.Inmobiliaria.demo.entity.ContratoLote cl : lotes) {
                    if (cl.getLote() != null && cl.getLote().getArea() != null) {
                        areaTotal = areaTotal.add(cl.getLote().getArea());
                    }
                }
                dto.setAreaTotal(areaTotal);
            }

            resultado.add(dto);
        }

        // Ordenar por programa, luego manzana, luego lote
        resultado.sort(java.util.Comparator
                .comparing((com.Inmobiliaria.demo.dto.ListaContratoDTO d) ->
                        d.getNombrePrograma() != null ? d.getNombrePrograma() : "",
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                .thenComparing(d -> d.getManzana() != null ? d.getManzana() : "",
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                .thenComparing(d -> d.getNumeroLote() != null ? d.getNumeroLote() : "",
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));

        return resultado;
    }
}