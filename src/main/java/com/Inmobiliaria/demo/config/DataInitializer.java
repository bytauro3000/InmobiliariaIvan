package com.Inmobiliaria.demo.config;

import java.math.BigDecimal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import com.Inmobiliaria.demo.entity.Empresa;
import com.Inmobiliaria.demo.entity.SerieEgreso;
import com.Inmobiliaria.demo.enums.EmpresaMarca;
import com.Inmobiliaria.demo.enums.TipoCalculoMora;
import com.Inmobiliaria.demo.repository.EmpresaRepository;
import com.Inmobiliaria.demo.repository.SerieEgresoRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final EmpresaRepository empresaRepository;
    private final SerieEgresoRepository serieEgresoRepository;

    @Value("${empresa.inicial.marca:IVAN}")
    private String marcaInicial;
    @Value("${empresa.inicial.nombre-legal:}")
    private String nombreLegalInicial;
    @Value("${empresa.inicial.nombre-comercial:}")
    private String nombreComercialInicial;
    @Value("${empresa.inicial.ruc:}")
    private String rucInicial;
    @Value("${empresa.inicial.direccion:}")
    private String direccionInicial;
    @Value("${empresa.inicial.telefono:}")
    private String telefonoInicial;
    @Value("${empresa.inicial.celular:}")
    private String celularInicial;
    @Value("${empresa.inicial.email:}")
    private String emailInicial;
    @Value("${empresa.inicial.logo-url:}")
    private String logoUrlInicial;
    @Value("${empresa.inicial.logo-small-url:}")
    private String logoSmallUrlInicial;
    @Value("${empresa.inicial.pagina-web:}")
    private String paginaWebInicial;
    @Value("${empresa.inicial.representante-legal:}")
    private String representanteLegalInicial;
    @Value("${empresa.inicial.representante-dni:}")
    private String representanteDniInicial;
    @Value("${empresa.inicial.partida-electronica:}")
    private String partidaElectronicaInicial;
    @Value("${empresa.inicial.ubigeo:}")
    private String ubigeoInicial;
    @Value("${empresa.inicial.distrito:}")
    private String distritoInicial;
    @Value("${empresa.inicial.provincia:}")
    private String provinciaInicial;
    @Value("${empresa.inicial.departamento:}")
    private String departamentoInicial;
    @Value("${empresa.inicial.notificacion-email:}")
    private String notificacionEmailInicial;
    @Value("${empresa.inicial.mora-porcentaje:}")
    private String moraPorcentajeInicial;
    @Value("${empresa.inicial.mora-monto-diario:}")
    private String moraMontoDiarioInicial;
    @Value("${empresa.inicial.mora-tasa-diaria:}")
    private String moraTasaDiariaInicial;

    @Override
    public void run(String... args) {
        inicializarSerieEgreso();

        if (empresaRepository.count() > 0) {
            log.info("Ya existe empresa configurada, se omite la inicialización.");
            return;
        }

        EmpresaMarca marca = resolverMarcaInicial();
        Empresa e;
        if (marca == EmpresaMarca.VMA) {
            e = construirEmpresaVma();
            empresaRepository.save(e);
            log.info("Empresa inicializada con datos de INMOBILIARIA & INVERSIONES VMA E.I.R.L.");
        } else if (marca == EmpresaMarca.MERRUIC) {
            e = construirEmpresaIvan();
            e.setMarca(EmpresaMarca.MERRUIC);
            empresaRepository.save(e);
            log.info("Empresa inicializada con marca MERRUIC.");
        } else {
            e = construirEmpresaIvan();
            empresaRepository.save(e);
            log.info("Empresa inicializada con datos de INMOBILIARIA CONSTRUCTORA IVAN E.I.R.L.");
        }
    }

    private EmpresaMarca resolverMarcaInicial() {
        if (marcaInicial == null || marcaInicial.isBlank()) {
            return EmpresaMarca.IVAN;
        }
        try {
            return EmpresaMarca.valueOf(marcaInicial.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Marca inicial invalida '{}'; se usara IVAN.", marcaInicial);
            return EmpresaMarca.IVAN;
        }
    }

    private Empresa construirEmpresaIvan() {
        Empresa e = new Empresa();
        e.setNombreLegal("INMOBILIARIA CONSTRUCTORA IVAN E.I.R.L.");
        e.setNombreComercial("Inmobiliaria IVAN E.I.R.L.");
        e.setRuc("20537853108");
        e.setMarca(EmpresaMarca.IVAN);
        e.setDireccion("Av. Alfredo Mendiola N° 3623 - 3er. Piso Of. 301 - Urb. Panamericana Norte, Los Olivos - Lima");
        e.setTelefono("(01) 413-8679");
        e.setCelular("987 891 788");
        e.setEmail("inmobiliariaivan.eirl@gmail.com");
        e.setLogoUrl("https://res.cloudinary.com/dlgqaifrk/image/upload/f_auto,q_auto/v1785124181/logo3DIvan_hqmnav.png");
        e.setLogoSmallUrl("https://res.cloudinary.com/dlgqaifrk/image/upload/v1785129342/logoIVANg_1785129341505.png");
        e.setPaginaWeb("https://inmobiliaria-ivan.vercel.app");

        e.setTipoCalculoMora(TipoCalculoMora.PORCENTAJE_MAS_DIARIO);
        e.setMoraPorcentaje(new BigDecimal("0.05"));
        e.setMoraMontoDiario(new BigDecimal("1.00"));

        e.setRepresentanteLegal("OLMEDO SILVA LOPEZ");
        e.setRepresentanteDni("19404451");
        e.setPartidaElectronica("12561792");

        e.setUbigeo("150117");
        e.setDistrito("LOS OLIVOS");
        e.setProvincia("LIMA");
        e.setDepartamento("LIMA");

        e.setNotificacionEmail("bytauro2016@gmail.com");
        e.setActiva(true);
        return e;
    }

    private Empresa construirEmpresaVma() {
        Empresa e = new Empresa();
        e.setNombreLegal(valorO("INMOBILIARIA & INVERSIONES VMA E.I.R.L.", nombreLegalInicial));
        e.setNombreComercial(valorO("Inmobiliaria VMA", nombreComercialInicial));
        e.setRuc(valorO("20562782576", rucInicial));
        e.setMarca(EmpresaMarca.VMA);
        e.setDireccion(blankToNull(direccionInicial));
        e.setTelefono(blankToNull(telefonoInicial));
        e.setCelular(blankToNull(celularInicial));
        e.setEmail(blankToNull(emailInicial));
        e.setLogoUrl(valorO(
                "https://res.cloudinary.com/zqesxvev/image/upload/f_auto,q_auto,w_400/v1797398897/Gemini_Generated_Image_96fa713745b55cb7.png",
                logoUrlInicial));
        e.setLogoSmallUrl(valorO(
                "https://res.cloudinary.com/zqesxvev/image/upload/f_auto,q_auto,w_240/v1797398897/Gemini_Generated_Image_96fa713745b55cb7.png",
                logoSmallUrlInicial));
        e.setPaginaWeb(blankToNull(paginaWebInicial));

        e.setTipoCalculoMora(TipoCalculoMora.PORCENTAJE_MAS_DIARIO);
        e.setMoraPorcentaje(valorDecimalO("0.05", moraPorcentajeInicial));
        e.setMoraMontoDiario(valorDecimalO("1.00", moraMontoDiarioInicial));
        e.setMoraTasaDiaria(blankToNullDecimal(moraTasaDiariaInicial));

        e.setRepresentanteLegal(blankToNull(representanteLegalInicial));
        e.setRepresentanteDni(blankToNull(representanteDniInicial));
        e.setPartidaElectronica(blankToNull(partidaElectronicaInicial));

        e.setUbigeo(valorO("150117", ubigeoInicial));
        e.setDistrito(valorO("LOS OLIVOS", distritoInicial));
        e.setProvincia(valorO("LIMA", provinciaInicial));
        e.setDepartamento(valorO("LIMA", departamentoInicial));

        e.setNotificacionEmail(blankToNull(notificacionEmailInicial));
        e.setActiva(true);
        return e;
    }

    private static String valorO(String defecto, String valor) {
        return valor == null || valor.isBlank() ? defecto : valor.trim();
    }

    private static String blankToNull(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static BigDecimal valorDecimalO(String defecto, String valor) {
        return valor == null || valor.isBlank() ? new BigDecimal(defecto) : new BigDecimal(valor.trim());
    }

    private static BigDecimal blankToNullDecimal(String valor) {
        return valor == null || valor.isBlank() ? null : new BigDecimal(valor.trim());
    }

    /** Garantiza que exista el contador de la serie de egresos EG01. */
    private void inicializarSerieEgreso() {
        if (serieEgresoRepository.findBySerie("EG01").isEmpty()) {
            SerieEgreso s = new SerieEgreso();
            s.setSerie("EG01");
            s.setUltimoNumero(0);
            serieEgresoRepository.save(s);
            log.info("Serie de egresos EG01 inicializada.");
        }
    }
}
