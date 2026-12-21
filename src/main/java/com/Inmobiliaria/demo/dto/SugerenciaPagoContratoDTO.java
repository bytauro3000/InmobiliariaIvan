package com.Inmobiliaria.demo.dto;

import com.Inmobiliaria.demo.enums.TipoComprobante;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SugerenciaPagoContratoDTO {
    private TipoComprobante tipoComprobante;
    private String numeroComprobante;
    private Integer maximaLetraPagada;
}
