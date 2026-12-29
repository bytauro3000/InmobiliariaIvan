package com.Inmobiliaria.demo.service;
 
import java.math.BigDecimal;
 
public interface TipoCambioService {
 
    // Precio de mercado — directo de la API
    BigDecimal obtenerTipoCambioOficial();
 
    // Precio empresa para contratos (usado en formularios de contrato)
    BigDecimal obtenerTipoCambioEmpresa();
 
    BigDecimal obtenerTipoCambioCompra();

    BigDecimal obtenerTipoCambioVenta();
}