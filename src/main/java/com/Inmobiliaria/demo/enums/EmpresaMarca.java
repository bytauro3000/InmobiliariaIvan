package com.Inmobiliaria.demo.enums;

import com.Inmobiliaria.demo.entity.Empresa;

public enum EmpresaMarca {
    IVAN,
    MERRUIC,
    VMA;

    public static EmpresaMarca resolver(Empresa empresa) {
        if (empresa == null) {
            return IVAN;
        }
        if (empresa.getMarca() != null) {
            return empresa.getMarca();
        }
        if ("20552273223".equals(empresa.getRuc())) {
            return MERRUIC;
        }
        if ("20562782576".equals(empresa.getRuc())) {
            return VMA;
        }
        return IVAN;
    }
}
