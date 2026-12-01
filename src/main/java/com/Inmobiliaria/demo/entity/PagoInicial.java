package com.Inmobiliaria.demo.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "pago_inicial", indexes = {
    @Index(name = "idx_pago_inicial_fecha_anulado", columnList = "fecha_pago, anulado")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PagoInicial extends PagoBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_pago_inicial")
    private Integer idPagoInicial;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_contrato", nullable = false)
    private Contrato contrato;

    @Column(name = "fecha_operacion")
    private LocalDateTime fechaOperacion;
}