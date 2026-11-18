package com.tuti.common;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import com.tuti.daos.dto.FacturaRequest;
import com.tuti.daos.dto.RegistrarPagoRequest;
import com.tuti.daos.utilidades.MedioPago;

class ContratosEntradaTests {
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void cerrar() { FACTORY.close(); }

    @Test void facturaMensualAdmiteSoloContratoYPeriodo() {
        assertTrue(VALIDATOR.validate(factura("2026-11")).isEmpty());
    }
    @Test void facturaRechazaMesInvalido() {
        assertFalse(VALIDATOR.validate(factura("2026-13")).isEmpty());
    }
    @Test void facturaRechazaContratoNoPositivo() {
        FacturaRequest f = factura("2026-11"); f.setContratoId(0L);
        assertFalse(VALIDATOR.validate(f).isEmpty());
    }
    @Test void adicionalRequiereImportePositivoConDosDecimales() {
        for (String importe : new String[]{"0", "-1", "10.001", "10000000000"}) {
            FacturaRequest f = factura("2026-11"); f.setImporte(new BigDecimal(importe));
            assertFalse(VALIDATOR.validate(f).isEmpty(), importe);
        }
    }
    @Test void pagoAdmiteInteresCeroYFechaOmitida() {
        assertTrue(VALIDATOR.validate(pago("250000.00", "0.00")).isEmpty());
    }
    @Test void pagoRequiereInteresAunqueSeaCero() {
        assertFalse(VALIDATOR.validate(new RegistrarPagoRequest(1L, null,
                MedioPago.EFECTIVO, new BigDecimal("250000.00"), null)).isEmpty());
    }
    @Test void pagoRechazaInteresNegativo() {
        assertFalse(VALIDATOR.validate(pago("250000.00", "-1.00")).isEmpty());
    }
    @Test void pagoRechazaImporteCero() {
        assertFalse(VALIDATOR.validate(pago("0.00", "0.00")).isEmpty());
    }
    @Test void importeRechazaMasDeDosDecimales() {
        assertFalse(VALIDATOR.validate(pago("250000.001", "0.00")).isEmpty());
    }
    @Test void camposObligatoriosFaltantes() {
        assertEquals(4, VALIDATOR.validate(new RegistrarPagoRequest(null, null, null, null, null)).size());
    }
    private FacturaRequest factura(String periodo) {
        FacturaRequest f = new FacturaRequest(); f.setContratoId(9001L); f.setPeriodo(periodo); return f;
    }
    private RegistrarPagoRequest pago(String importe, String interes) {
        return new RegistrarPagoRequest(1L, null, MedioPago.TRANSFERENCIA,
                new BigDecimal(importe), new BigDecimal(interes));
    }
}
