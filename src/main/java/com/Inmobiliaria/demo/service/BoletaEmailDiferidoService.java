package com.Inmobiliaria.demo.service;

import com.Inmobiliaria.demo.entity.Comprobante;
import com.Inmobiliaria.demo.entity.PagoLetras;
import com.Inmobiliaria.demo.enums.TipoComprobante;
import com.Inmobiliaria.demo.repository.PagoLetraRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Envía una copia de la boleta de venta al correo de prueba 2 minutos
 * después de registrada. No marca el comprobante como enviado, por lo que
 * el scheduler diario de comprobantes sigue funcionando normalmente.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BoletaEmailDiferidoService {

    public static final String DESTINATARIO_PRUEBA = "bytauro2026@gmail.com";
    private static final long SEGUNDOS_ESPERA = 120;

    private final TaskScheduler taskScheduler;
    private final PagoLetraRepository pagoLetraRepository;
    private final EmailService emailService;
    private final PlatformTransactionManager transactionManager;

    private final Set<Long> programados = ConcurrentHashMap.newKeySet();

    public void programarEnvioBoleta(Long idComprobante) {
        if (idComprobante == null || !programados.add(idComprobante)) {
            return;
        }

        log.info("Programando envío diferido de boleta (idComprobante={}) en {} segundos a {}",
                idComprobante, SEGUNDOS_ESPERA, DESTINATARIO_PRUEBA);

        taskScheduler.schedule(() -> {
            try {
                enviarBoleta(idComprobante);
            } catch (Exception e) {
                log.error("Error enviando boleta diferida idComprobante={}: {}", idComprobante, e.getMessage(), e);
            } finally {
                programados.remove(idComprobante);
            }
        }, Instant.now().plusSeconds(SEGUNDOS_ESPERA));
    }

    private void enviarBoleta(Long idComprobante) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        tx.executeWithoutResult(status -> {
            List<PagoLetras> pagos = pagoLetraRepository.findByComprobanteIdComprobante(idComprobante);
            if (pagos.isEmpty()) {
                log.warn("Boleta diferida idComprobante={} sin pagos asociados; se omite envío.", idComprobante);
                return;
            }

            Comprobante comp = pagos.get(0).getComprobante();
            if (comp == null
                    || comp.getTipoComprobante() != TipoComprobante.BOLETA
                    || comp.getSerie() == null
                    || !comp.getSerie().startsWith("B")) {
                log.info("Comprobante id={} no es boleta de venta electrónica; se omite correo diferido.", idComprobante);
                return;
            }

            log.info("Enviando boleta {} por correo diferido a {}",
                    comp.getNumeroCompleto(), DESTINATARIO_PRUEBA);
            emailService.enviarComprobanteATodos(pagos, List.of(DESTINATARIO_PRUEBA));
        });
    }
}
