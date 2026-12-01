package com.Inmobiliaria.demo.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.Inmobiliaria.demo.dto.IngresoDiarioDTO;
import com.Inmobiliaria.demo.dto.IngresoMensualDTO;

public interface DashboardService {
    Map<String, Long> contarEntidades();
    List<Object[]> contarContratosPorProgramaYTipo();
    IngresoDiarioDTO obtenerIngresosDiarios(LocalDate fecha);
    List<IngresoMensualDTO> getIngresosPorMes(LocalDate desde, LocalDate hasta);
}
