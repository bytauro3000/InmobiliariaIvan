package com.Inmobiliaria.demo.service;

import com.Inmobiliaria.demo.dto.apisunat.ApiSunatBoletaRequest;
import com.Inmobiliaria.demo.dto.apisunat.ApiSunatBoletaResponse;
import com.Inmobiliaria.demo.dto.apisunat.ApiSunatCreditNoteRequest;
import com.Inmobiliaria.demo.dto.apisunat.ApiSunatListResponse;
import com.Inmobiliaria.demo.entity.Cliente;
import com.Inmobiliaria.demo.entity.Comprobante;
import com.Inmobiliaria.demo.entity.Contrato;
import com.Inmobiliaria.demo.entity.ContratoLote;
import com.Inmobiliaria.demo.enums.EmpresaMarca;
import com.Inmobiliaria.demo.enums.TipoCliente;
import com.Inmobiliaria.demo.enums.TipoComprobante;
import com.Inmobiliaria.demo.service.EmpresaService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Cliente de la API SUNAT propia (plataforma multi-tenant desplegada aparte).
 *
 * Envia boletas a POST /api/v1/boletas identificandose como la empresa del tenant
 * mediante las cabeceras X-Api-Key / X-Api-Secret (cada empresa tiene las suyas).
 * El envio a SUNAT es asincrono en la plataforma: aqui solo se registra la boleta
 * (estado ENVIADO); el CDR/aceptacion se consulta despues en la propia plataforma.
 */
@Service
@RequiredArgsConstructor
public class SunatApiSunatClient {

    private static final Logger log = LoggerFactory.getLogger(SunatApiSunatClient.class);
    private static final DateTimeFormatter FECHA_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final RestTemplate restTemplate = buildRestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${apisunat.base-url:https://api-sunat-4c91.onrender.com/api/v1}")
    private String baseUrl;

    @Value("${apisunat.api-key:}")
    private String apiKey;

    @Value("${apisunat.api-secret:}")
    private String apiSecret;

    private final EmpresaService empresaService;

    private static RestTemplate buildRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(30_000);
        return new RestTemplate(factory);
    }

    /**
     * Registra una boleta en la API SUNAT propia (que luego la envia a SUNAT).
     * Devuelve un Map con estadoSunat = ENVIADO | ACEPTADA | ERROR y el mensaje.
     *
     * api-sunat crea la boleta de forma asincrona: el POST responde "enviado"
     * sin hash, y SUNAT la procesa en segundo plano. Para que el monolito pueda
     * guardar el hash del CDR (y asi generar el PDF de boleta electronica y no
     * el de recibo), se consulta GET /boletas/{id} hasta que SUNAT responda.
     */
    public Map<String, Object> enviarBoleta(Cliente cliente, Contrato contrato,
                                            Comprobante comprobante, BigDecimal monto,
                                            String descripcionDetalle,
                                            String numeroOperacion) {
        ApiSunatBoletaRequest request = buildRequest(cliente, contrato, comprobante, monto, descripcionDetalle, numeroOperacion);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Api-Key", apiKey);
        headers.set("X-Api-Secret", apiSecret);
        HttpEntity<ApiSunatBoletaRequest> entity = new HttpEntity<>(request, headers);

        // ── IDEMPOTENCIA: si la boleta (serie+correlativo) ya existe en api-sunat,
        //    se REUTILIZA en vez de volver a crearla (evita "correlativo ya existe"
        //    tras un reintento donde el envío anterior a SUNAT sí se completó pero
        //    el monolito cortó por timeout y dio rollback).
        Map<String, Object> previa = consultarEstadoComprobante(
                comprobante.getSerie(), comprobante.getNumero(), TipoComprobante.BOLETA);
        String estadoPrevia = (String) previa.get("estadoSunat");

        if ("ACEPTADA".equals(estadoPrevia)) {
            log.info("Boleta {} ya ACEPTADA por SUNAT; se reutiliza (hash={}).",
                    comprobante.getNumeroCompleto(), previa.get("hash"));
            Map<String, Object> result = new HashMap<>();
            result.put("estadoSunat", "ACEPTADA");
            result.put("numeroCompleto", comprobante.getNumeroCompleto());
            if (previa.get("hash") != null) {
                result.put("hash", previa.get("hash"));
            }
            result.put("mensaje", "Boleta ya aceptada previamente por SUNAT; se reutiliza.");
            return result;
        }
        if ("RECHAZADA".equals(estadoPrevia)) {
            log.warn("Boleta {} ya RECHAZADA en API SUNAT ({}); no se reenvía automáticamente.",
                    comprobante.getNumeroCompleto(), previa.get("mensaje"));
            Map<String, Object> result = new HashMap<>();
            result.put("estadoSunat", "ERROR");
            result.put("numeroCompleto", comprobante.getNumeroCompleto());
            result.put("mensaje", previa.getOrDefault("mensaje", "Boleta rechazada previamente por SUNAT."));
            result.put("codigoError", previa.get("codigoError"));
            return result;
        }
        if ("PENDIENTE".equals(estadoPrevia)) {
            // Existe pero SUNAT aún no resuelve (enviado/pendiente tras timeout previo).
            // NO se re-POSTea (sería duplicado); se espera/resuelve y se reutiliza.
            Integer apiId = (Integer) previa.get("apiSunatId");
            Map<String, Object> result = new HashMap<>();
            result.put("numeroCompleto", comprobante.getNumeroCompleto());
            if (apiId != null) {
                result.put("apiSunatId", apiId);
                result.putAll(esperarAceptacionYSacarHash(apiId));
            }
            result.putIfAbsent("estadoSunat", "ENVIADO");
            result.put("mensaje", "Boleta ya existe en API SUNAT; se reutiliza sin reenviar.");
            log.info("Boleta {} existe en API SUNAT (estado previo PENDIENTE); se reutiliza sin reenviar.",
                    comprobante.getNumeroCompleto());
            return result;
        }
        // NO_ENCONTRADO o ERROR (de red en la consulta): se continúa con la creación normal.

        String url = baseUrl + "/boletas";
        log.info("Enviando boleta {} a API SUNAT: {}", comprobante.getNumeroCompleto(), url);

        try {
            ResponseEntity<ApiSunatBoletaResponse> response =
                    restTemplate.postForEntity(url, entity, ApiSunatBoletaResponse.class);
            Map<String, Object> result = parseSuccess(response);

            Integer apiSunatId = (Integer) result.get("apiSunatId");
            if (apiSunatId != null && "ENVIADO".equals(result.get("estadoSunat"))) {
                result.putAll(esperarAceptacionYSacarHash(apiSunatId));
            }
            return result;
        } catch (HttpClientErrorException e) {
            String body = e.getResponseBodyAsString();
            // Defensa: si el correlativo ya existe (carrera entre el pre-check y el
            // POST), reutilizar la boleta existente en vez de fallar.
            if (e.getStatusCode().value() == 422 && body != null && body.contains("ya existe")) {
                log.warn("Boleta {} duplicada en API SUNAT durante el POST; se reutiliza la existente.",
                        comprobante.getNumeroCompleto());
                return reutilizarTrasDuplicado(comprobante);
            }
            log.error("API SUNAT respondio error: status={}, body={}", e.getStatusCode().value(), body);
            return error(body);
        } catch (HttpServerErrorException e) {
            log.error("API SUNAT respondio error: status={}, body={}",
                    e.getStatusCode().value(), e.getResponseBodyAsString());
            return error(e.getResponseBodyAsString());
        } catch (Exception e) {
            log.error("Error al enviar boleta a API SUNAT: {}", e.getMessage(), e);
            Map<String, Object> result = new HashMap<>();
            result.put("estadoSunat", "ERROR");
            result.put("mensaje", e.getMessage());
            return result;
        }
    }

    /**
     * Reutiliza una boleta que api-sunat reporta como ya existente (duplicado
     * detectado en el POST). Consulta su estado y devuelve el resultado
     * apropiado (ACEPTADA con hash / ENVIADO / ERROR si rechazada).
     */
    private Map<String, Object> reutilizarTrasDuplicado(Comprobante comprobante) {
        Map<String, Object> previa = consultarEstadoComprobante(
                comprobante.getSerie(), comprobante.getNumero(), TipoComprobante.BOLETA);
        String estado = (String) previa.get("estadoSunat");

        Map<String, Object> result = new HashMap<>();
        result.put("numeroCompleto", comprobante.getNumeroCompleto());

        if ("ACEPTADA".equals(estado)) {
            result.put("estadoSunat", "ACEPTADA");
            if (previa.get("hash") != null) {
                result.put("hash", previa.get("hash"));
            }
            result.put("mensaje", "Boleta ya aceptada por SUNAT; se reutiliza.");
            return result;
        }
        if ("RECHAZADA".equals(estado)) {
            result.put("estadoSunat", "ERROR");
            result.put("mensaje", previa.getOrDefault("mensaje", "Boleta rechazada por SUNAT."));
            result.put("codigoError", previa.get("codigoError"));
            return result;
        }

        Integer apiId = (Integer) previa.get("apiSunatId");
        if (apiId != null) {
            result.put("apiSunatId", apiId);
            result.putAll(esperarAceptacionYSacarHash(apiId));
        }
        result.putIfAbsent("estadoSunat", "ENVIADO");
        result.put("mensaje", "Boleta ya existe en API SUNAT; se reutiliza.");
        return result;
    }

    /**
     * Consulta el estado de la boleta creada hasta que SUNAT la procese
     * (aceptado/rechazado) y extrae el hash del CDR si existe.
     * Timeout total ~25s (5 intentos x 5s). No lanza: devuelve lo que haya.
     */
    private Map<String, Object> esperarAceptacionYSacarHash(Integer apiSunatId) {
        Map<String, Object> extra = new HashMap<>();
        String url = baseUrl + "/boletas/" + apiSunatId;
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Api-Key", apiKey);
        headers.set("X-Api-Secret", apiSecret);

        int maxIntentos = 5;
        int sleepMs = 5000;

        for (int i = 1; i <= maxIntentos; i++) {
            try {
                Thread.sleep(sleepMs);
                ResponseEntity<ApiSunatBoletaResponse> resp =
                        restTemplate.getForEntity(url, ApiSunatBoletaResponse.class, headers);
                ApiSunatBoletaResponse body = resp.getBody();
                ApiSunatBoletaResponse.Sunat sunat = body != null && body.getDatos() != null
                        ? body.getDatos().getSunat() : null;

                if (sunat == null) {
                    continue;
                }
                String estado = sunat.getEstado();

                if ("aceptado".equalsIgnoreCase(estado)) {
                    extra.put("estadoSunat", "ACEPTADA");
                    if (sunat.getHashCpe() != null && !sunat.getHashCpe().isBlank()) {
                        extra.put("hash", sunat.getHashCpe());
                    }
                    if (sunat.getDescripcion() != null) {
                        extra.put("mensaje", sunat.getDescripcion());
                    }
                    log.info("API SUNAT boleta {} procesada: aceptada con hash", apiSunatId);
                    break;
                }

                if ("rechazado".equalsIgnoreCase(estado)) {
                    extra.put("estadoSunat", "ERROR");
                    String msgRechazado = sunat.getDescripcion() != null
                            ? sunat.getDescripcion()
                            : "Boleta rechazada por SUNAT";
                    extra.put("mensaje", msgRechazado);
                    extra.put("codigoError", extraerCodigoError(msgRechazado));
                    log.warn("API SUNAT boleta {} rechazada: {}", apiSunatId, msgRechazado);
                    break;
                }

                // "enviado" o "pendiente": reintentar
            } catch (HttpClientErrorException | HttpServerErrorException e) {
                log.warn("API SUNAT consulta boleta {} error (intento {}): {}", apiSunatId, i, e.getResponseBodyAsString());
            } catch (Exception e) {
                log.warn("API SUNAT consulta boleta {} error (intento {}): {}", apiSunatId, i, e.getMessage());
            }
        }

        return extra;
    }

    /**
     * Registra una nota de crédito en la API SUNAT propia (que luego la envia a SUNAT).
     * Solo aplica a notas de crédito contra boletas (doc_afectado_tipo = 03).
     * Devuelve un Map con estadoSunat = ENVIADO | ACEPTADA | ERROR y el mensaje.
     */
    public Map<String, Object> enviarNotaCredito(Cliente cliente, Contrato contrato,
                                                 Comprobante notaCredito,
                                                 Comprobante comprobanteOriginal,
                                                 BigDecimal monto,
                                                 String descripcionDetalle,
                                                 String codMotivo,
                                                 String desMotivo) {
        ApiSunatCreditNoteRequest request = buildCreditNoteRequest(
                cliente, contrato, notaCredito, comprobanteOriginal, monto, descripcionDetalle, codMotivo, desMotivo);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Api-Key", apiKey);
        headers.set("X-Api-Secret", apiSecret);
        HttpEntity<ApiSunatCreditNoteRequest> entity = new HttpEntity<>(request, headers);

        String url = baseUrl + "/notas-credito";
        log.info("Enviando nota de credito {} a API SUNAT (anula {}): {}",
                notaCredito.getNumeroCompleto(), comprobanteOriginal.getNumeroCompleto(), url);

        try {
            ResponseEntity<ApiSunatBoletaResponse> response =
                    restTemplate.postForEntity(url, entity, ApiSunatBoletaResponse.class);
            return parseSuccess(response);
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("API SUNAT respondio error: status={}, body={}",
                    e.getStatusCode().value(), e.getResponseBodyAsString());
            return error(e.getResponseBodyAsString());
        } catch (Exception e) {
            log.error("Error al enviar nota de credito a API SUNAT: {}", e.getMessage(), e);
            Map<String, Object> result = new HashMap<>();
            result.put("estadoSunat", "ERROR");
            result.put("mensaje", e.getMessage());
            return result;
        }
    }

    /**
     * Consulta el estado de un comprobante específico en api-sunat.
     * Devuelve un Map con:
     * - estadoSunat: ACEPTADA | RECHAZADA | PENDIENTE | NO_ENCONTRADO | ERROR
     * - hash: hash del CDR (si está aceptado)
     * - codigoError: código de rechazo de SUNAT (si está rechazado)
     */
    public Map<String, Object> consultarEstadoComprobante(String serie, Integer correlativo, TipoComprobante tipo) {
        String endpoint = tipo == TipoComprobante.NOTA_CREDITO ? "/notas-credito" : "/boletas";
        String url = baseUrl + endpoint + "?serie=" + serie + "&correlativo=" + correlativo + "&por_pagina=1";

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Api-Key", apiKey);
        headers.set("X-Api-Secret", apiSecret);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        Map<String, Object> result = new HashMap<>();

        try {
            ResponseEntity<ApiSunatListResponse> response = restTemplate.exchange(
                    url, HttpMethod.GET, entity, ApiSunatListResponse.class);

            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                result.put("estadoSunat", "ERROR");
                result.put("mensaje", "Error HTTP: " + response.getStatusCode());
                return result;
            }

            ApiSunatListResponse body = response.getBody();
            ApiSunatListResponse.Contenedor cont = body != null ? body.getDatos() : null;
            if (cont == null || cont.getDatos() == null || cont.getDatos().isEmpty()) {
                result.put("estadoSunat", "NO_ENCONTRADO");
                result.put("mensaje", "Comprobante no encontrado en api-sunat");
                return result;
            }

            ApiSunatListResponse.Dato dato = cont.getDatos().get(0);
            result.put("apiSunatId", dato.getId());
            ApiSunatListResponse.Sunat sunat = dato.getSunat();

            if (sunat == null || sunat.getEstado() == null) {
                result.put("estadoSunat", "PENDIENTE");
                return result;
            }

            String estado = sunat.getEstado().toLowerCase();
            switch (estado) {
                case "aceptado":
                    result.put("estadoSunat", "ACEPTADA");
                    if (sunat.getHashCpe() != null && !sunat.getHashCpe().isBlank()) {
                        result.put("hash", sunat.getHashCpe());
                    }
                    break;
                case "rechazado":
                    result.put("estadoSunat", "RECHAZADA");
                    if (sunat.getCodigo() != null) {
                        result.put("codigoError", sunat.getCodigo());
                    }
                    if (sunat.getDescripcion() != null) {
                        result.put("mensaje", sunat.getDescripcion());
                    }
                    break;
                default:
                    result.put("estadoSunat", "PENDIENTE");
                    break;
            }

            return result;
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.warn("API SUNAT consulta comprobante {}-{} error: {}", serie, correlativo, e.getResponseBodyAsString());
            result.put("estadoSunat", "ERROR");
            result.put("mensaje", e.getResponseBodyAsString());
            return result;
        } catch (Exception e) {
            log.warn("API SUNAT consulta comprobante {}-{} error: {}", serie, correlativo, e.getMessage());
            result.put("estadoSunat", "ERROR");
            result.put("mensaje", e.getMessage());
            return result;
        }
    }

    /**
     * Descarga el XML y el CDR (ZIP) de una boleta desde API-SUNAT.
     * Busca el id de la boleta por serie+correlativo y luego usa los endpoints
     * /boletas/{id}/xml y /boletas/{id}/cdr con las credenciales del tenant.
     */
    public ArchivosBoleta obtenerArchivosBoleta(String serie, Integer correlativo) {
        Map<String, Object> estado = consultarEstadoComprobante(serie, correlativo, TipoComprobante.BOLETA);
        Integer apiSunatId = (Integer) estado.get("apiSunatId");

        if (apiSunatId == null) {
            log.warn("No se encontró ID en API SUNAT para la boleta {}-{}; no se pueden descargar XML/CDR.",
                    serie, correlativo);
            return new ArchivosBoleta(null, null);
        }

        byte[] xml = descargarArchivoBoleta(apiSunatId, "xml");
        byte[] cdr = descargarArchivoBoleta(apiSunatId, "cdr");
        return new ArchivosBoleta(xml, cdr);
    }

    private byte[] descargarArchivoBoleta(Integer apiSunatId, String formato) {
        String url = baseUrl + "/boletas/" + apiSunatId + "/" + formato;
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Api-Key", apiKey);
        headers.set("X-Api-Secret", apiSecret);

        try {
            ResponseEntity<byte[]> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
            byte[] body = response.getBody();
            if (response.getStatusCode().is2xxSuccessful() && body != null && body.length > 0) {
                log.info("Descargado {} de boleta API SUNAT id={} ({} bytes).", formato, apiSunatId, body.length);
                return body;
            }
            log.warn("API SUNAT no devolvió {} para boleta id={} (status={}).",
                    formato, apiSunatId, response.getStatusCode());
            return null;
        } catch (HttpClientErrorException e) {
            log.warn("API SUNAT {} no disponible para boleta id={}: status={}, body={}",
                    formato, apiSunatId, e.getStatusCode().value(), e.getResponseBodyAsString());
            return null;
        } catch (Exception e) {
            log.warn("Error descargando {} de boleta id={} desde API SUNAT: {}",
                    formato, apiSunatId, e.getMessage());
            return null;
        }
    }

    public record ArchivosBoleta(byte[] xml, byte[] cdr) {}

    private ApiSunatCreditNoteRequest buildCreditNoteRequest(Cliente cliente, Contrato contrato,
                                                             Comprobante notaCredito,
                                                             Comprobante comprobanteOriginal,
                                                             BigDecimal monto,
                                                             String descripcionDetalle,
                                                             String codMotivo,
                                                             String desMotivo) {
        String moneda = contrato.getMoneda() != null ? contrato.getMoneda().name() : "PEN";
        String fecha = notaCredito.getFechaEmision() instanceof LocalDate
                ? notaCredito.getFechaEmision().format(FECHA_FMT)
                : String.valueOf(notaCredito.getFechaEmision());

        // Datos del distrito del cliente (ubigeo SUNAT), si existen.
        String ubigeo = null;
        String distrito = null;
        String provincia = null;
        String departamento = null;
        if (cliente.getDistrito() != null) {
            ubigeo = cliente.getDistrito().getCodigoUbigeo();
            distrito = cliente.getDistrito().getNombre();
            provincia = cliente.getDistrito().getProvincia();
            departamento = derivarDepartamento(ubigeo);
        }

        ApiSunatCreditNoteRequest.Cliente clienteApi = ApiSunatCreditNoteRequest.Cliente.builder()
                .tipoDoc(mapTipoDocumento(cliente.getTipoCliente()))
                .numDoc(cliente.getNumDoc())
                .razonSocial(buildRazonSocial(cliente))
                .direccion(cliente.getDireccion())
                .ubigeo(ubigeo)
                .distrito(distrito)
                .provincia(provincia)
                .departamento(departamento)
                .build();

        ApiSunatCreditNoteRequest.Item item = ApiSunatCreditNoteRequest.Item.builder()
                .codigo("SERV001")
                .descripcion(descripcionDetalle)
                .unidad("NIU")
                .cantidad(BigDecimal.ONE)
                .precioUnitario(monto)
                .tipAfeIgv("30") // inafecto — venta de terreno
                .build();

        return ApiSunatCreditNoteRequest.builder()
                .serie(notaCredito.getSerie())
                .correlativo(notaCredito.getNumero())
                .fechaEmision(fecha)
                .tipoMoneda(moneda)
                .enviarAutomatico(Boolean.TRUE)
                // observacion NO se envía en NCs: Note de Greenter no tiene setObservacion(),
                // y el catálogo 52 de SUNAT no tiene código para "observación libre".
                // El motivo ya va en des_motivo.
                .cliente(clienteApi)
                .docAfectadoTipo("03") // boleta — las NC de MERRUIC siempre son contra boletas
                .docAfectadoSerie(comprobanteOriginal.getSerie())
                .docAfectadoCorrelativo(String.valueOf(comprobanteOriginal.getNumero()))
                .codMotivo(codMotivo)
                .desMotivo(desMotivo)
                .items(Collections.singletonList(item))
                .build();
    }

    private Map<String, Object> parseSuccess(ResponseEntity<ApiSunatBoletaResponse> response) {
        Map<String, Object> result = new HashMap<>();
        ApiSunatBoletaResponse body = response.getBody();

        if (!response.getStatusCode().is2xxSuccessful() || body == null) {
            result.put("estadoSunat", "ERROR");
            result.put("mensaje", "Error HTTP: " + response.getStatusCode());
            return result;
        }

        ApiSunatBoletaResponse.Datos datos = body.getDatos();
        ApiSunatBoletaResponse.Sunat sunat = datos != null ? datos.getSunat() : null;
        String estado = sunat != null ? sunat.getEstado() : null;
        String numero = datos != null ? datos.getNumeroCompleto() : null;
        String mensaje = body.getMensaje() != null
                ? body.getMensaje()
                : "Boleta creada y encolada en API SUNAT";

        if ("aceptado".equalsIgnoreCase(estado)) {
            result.put("estadoSunat", "ACEPTADA");
        } else if ("rechazado".equalsIgnoreCase(estado)) {
            result.put("estadoSunat", "ERROR");
            if (sunat != null && sunat.getDescripcion() != null) {
                mensaje = sunat.getDescripcion();
            }
            result.put("codigoError", extraerCodigoError(mensaje));
        } else {
            // "enviado" (o cualquier otro) → la plataforma la manda a SUNAT en segundo plano
            result.put("estadoSunat", "ENVIADO");
        }

        result.put("mensaje", mensaje);
        result.put("numeroCompleto", numero);
        if (datos != null) {
            result.put("apiSunatId", datos.getId());
        }

        // Exponer el hash del CDR (y el CDR si la plataforma lo devuelve) para que
        // el monolito pueda guardarlo en comprobante.hash_cdr y así generar el PDF
        // de boleta electrónica (formato SUNAT) en vez del recibo interno.
        if (sunat != null && sunat.getHashCpe() != null && !sunat.getHashCpe().isBlank()) {
            result.put("hash", sunat.getHashCpe());
        }

        log.info("API SUNAT resultado: estado={}, numero={}, mensaje={}", estado, numero, mensaje);
        return result;
    }

    private Map<String, Object> error(String responseBody) {
        Map<String, Object> result = new HashMap<>();
        result.put("estadoSunat", "ERROR");
        String msg = extraerMensajeError(responseBody);
        result.put("mensaje", msg);
        result.put("codigoError", extraerCodigoError(msg));
        return result;
    }

    /**
     * Extrae el código de error numérico del mensaje de SUNAT.
     * Formato típico: "3027: Valor no se encuentra..." → "3027"
     * También soporta: "0111: El usuario..." → "0111"
     */
    private String extraerCodigoError(String mensaje) {
        if (mensaje == null || mensaje.isBlank()) return null;
        // Buscar patrón "XXXX:" al inicio del mensaje
        int colonIdx = mensaje.indexOf(':');
        if (colonIdx >= 4 && colonIdx <= 6) {
            String codigo = mensaje.substring(0, colonIdx).trim();
            if (codigo.matches("\\d{4}")) {
                return codigo;
            }
        }
        return null;
    }

    private String extraerMensajeError(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "Error de API SUNAT";
        }
        try {
            Map<?, ?> parsed = objectMapper.readValue(responseBody, Map.class);
            if (parsed.get("mensaje") != null) {
                return parsed.get("mensaje").toString();
            }
            if (parsed.get("errores") != null) {
                return parsed.get("errores").toString();
            }
        } catch (Exception ignored) {
            // se devuelve el body crudo
        }
        return responseBody;
    }

    private ApiSunatBoletaRequest buildRequest(Cliente cliente, Contrato contrato,
                                               Comprobante comprobante, BigDecimal monto,
                                               String descripcionDetalle,
                                               String numeroOperacion) {
        String moneda = contrato.getMoneda() != null ? contrato.getMoneda().name() : "PEN";
        String fecha = comprobante.getFechaEmision() instanceof LocalDate
                ? comprobante.getFechaEmision().format(FECHA_FMT)
                : String.valueOf(comprobante.getFechaEmision());

        // Datos del distrito del cliente (ubigeo SUNAT), si existen.
        String ubigeo = null;
        String distrito = null;
        String provincia = null;
        String departamento = null;
        if (cliente.getDistrito() != null) {
            ubigeo = cliente.getDistrito().getCodigoUbigeo();
            distrito = cliente.getDistrito().getNombre();
            provincia = cliente.getDistrito().getProvincia();
            departamento = derivarDepartamento(ubigeo);
        }

        ApiSunatBoletaRequest.Cliente clienteApi = ApiSunatBoletaRequest.Cliente.builder()
                .tipoDoc(mapTipoDocumento(cliente.getTipoCliente()))
                .numDoc(cliente.getNumDoc())
                .razonSocial(buildRazonSocial(cliente))
                .direccion(cliente.getDireccion())
                .ubigeo(ubigeo)
                .distrito(distrito)
                .provincia(provincia)
                .departamento(departamento)
                .build();

        ApiSunatBoletaRequest.Item item = ApiSunatBoletaRequest.Item.builder()
                .codigo("SERV001")
                .descripcion(buildDescripcionDetalle(contrato, descripcionDetalle))
                .unidad("NIU")
                .cantidad(BigDecimal.ONE)
                .precioUnitario(monto)
                .tipAfeIgv("30") // inafecto — venta de terreno
                .build();

        return ApiSunatBoletaRequest.builder()
                .serie(comprobante.getSerie())
                .correlativo(comprobante.getNumero())
                .fechaEmision(fecha)
                .tipoMoneda(moneda)
                .formaPago("Contado")
                .enviarAutomatico(Boolean.TRUE)
                .observacion(buildObservacion(numeroOperacion))
                .cliente(clienteApi)
                .items(Collections.singletonList(item))
                .build();
    }

    private EmpresaMarca marcaActiva() {
        return EmpresaMarca.resolver(empresaService.obtenerActiva());
    }

    private boolean esMerruic() {
        return marcaActiva() == EmpresaMarca.MERRUIC;
    }

    private String buildObservacion(String numeroOperacion) {
        if (esMerruic() && numeroOperacion != null && !numeroOperacion.isBlank()) {
            return "NRO OPERACION: " + numeroOperacion;
        }
        return "OPERACION INAFECTA - VENTA DE TERRENO";
    }

    private String buildDescripcionDetalle(Contrato contrato, String descripcionDetalle) {
        EmpresaMarca marca = marcaActiva();
        if (marca != EmpresaMarca.MERRUIC && marca != EmpresaMarca.VMA) {
            return descripcionDetalle;
        }
        if (contrato.getLotes() == null || contrato.getLotes().isEmpty()) {
            return descripcionDetalle;
        }
        if (marca == EmpresaMarca.VMA) {
            return com.Inmobiliaria.demo.util.DescripcionLotesUtil.descripcionBoletaVma(contrato);
        }
        return com.Inmobiliaria.demo.util.DescripcionLotesUtil.descripcionBoletaMerruic(contrato);
    }

    private String mapTipoDocumento(TipoCliente tipoCliente) {
        if (tipoCliente == null) {
            return "1";
        }
        return switch (tipoCliente) {
            case NATURAL -> "1";
            case JURIDICO -> "6";
            case CE -> "4";
        };
    }

    private String buildRazonSocial(Cliente cliente) {
        if (cliente.getTipoCliente() == TipoCliente.JURIDICO) {
            return cliente.getNombre();
        }
        String nombre = cliente.getNombre() != null ? cliente.getNombre() : "";
        String apellidos = cliente.getApellidos() != null ? " " + cliente.getApellidos() : "";
        return (nombre + apellidos).trim();
    }

    /**
     * Deriva el nombre del departamento desde los 2 primeros dígitos del ubigeo.
     * Si el ubigeo es null o inválido, devuelve null.
     */
    private String derivarDepartamento(String ubigeo) {
        if (ubigeo == null || ubigeo.length() < 2) {
            return null;
        }
        return switch (ubigeo.substring(0, 2)) {
            case "01" -> "AMAZONAS";
            case "02" -> "ANCASH";
            case "03" -> "APURIMAC";
            case "04" -> "AREQUIPA";
            case "05" -> "AYACUCHO";
            case "06" -> "CAJAMARCA";
            case "07" -> "CALLAO";
            case "08" -> "CUSCO";
            case "09" -> "HUANCAVELICA";
            case "10" -> "HUANUCO";
            case "11" -> "ICA";
            case "12" -> "JUNIN";
            case "13" -> "LA LIBERTAD";
            case "14" -> "LAMBAYEQUE";
            case "15" -> "LIMA";
            case "16" -> "LORETO";
            case "17" -> "MADRE DE DIOS";
            case "18" -> "MOQUEGUA";
            case "19" -> "PASCO";
            case "20" -> "PIURA";
            case "21" -> "PUNO";
            case "22" -> "SAN MARTIN";
            case "23" -> "TACNA";
            case "24" -> "TUMBES";
            case "25" -> "UCAYALI";
            default -> null;
        };
    }
}
