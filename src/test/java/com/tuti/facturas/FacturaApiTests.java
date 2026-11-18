package com.tuti.facturas;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import com.tuti.daos.Application;
import com.tuti.daos.common.exception.ConflictoNegocioException;
import com.tuti.daos.dto.FacturaRequest;
import com.tuti.daos.dto.RegistrarPagoRequest;
import com.tuti.daos.service.FacturaService;
import com.tuti.daos.service.PagoService;
import com.tuti.daos.utilidades.MedioPago;
import com.tuti.soporte.RelojPruebas;

@SpringBootTest(classes = Application.class, properties = "spring.datasource.url=jdbc:h2:mem:facturas-test;MODE=MySQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(RelojPruebas.class)
class FacturaApiTests {
    @DynamicPropertySource
    static void mysqlTemporal(DynamicPropertyRegistry registry) {
        // Solo una instancia efimera: el puerto no es el de la base de desarrollo.
        if (Boolean.getBoolean("s02.mysql")) {
            registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:13307/hogarya_s02_test");
            registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
            registry.add("spring.datasource.username", () -> "root");
            registry.add("spring.datasource.password", () -> "");
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FacturaService facturas;
    @Autowired PagoService pagos;

    @BeforeEach
    void datos() {
        jdbc.update("DELETE FROM pagos");
        jdbc.update("DELETE FROM facturas");
        jdbc.update("DELETE FROM contratos");
        jdbc.update("""
                INSERT INTO contratos (id, fecha_inicio, duracion_meses, importe_mensual,
                    dia_vencimiento, estado, eliminado)
                VALUES (9001, '2026-01-01', 24, 250000.00, 10, 'ACTIVO', FALSE),
                       (9002, '2026-01-31', 1, 320000.00, 31, 'ACTIVO', FALSE)
                """);
    }

    @Test void recorridoEmitirConsultarPagarYRechazarOperacionesPosteriores() throws Exception {
        long id = emitirMensual();
        mvc.perform(get("/facturas/"+id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.estado").value("PENDIENTE"))
            .andExpect(jsonPath("$.mensual").value(true))
            .andExpect(jsonPath("$.fechaEmision").value("2026-11-07"))
            .andExpect(jsonPath("$._links.contrato.href").exists());
        var response = pagos.registrar(pago(id));
        mvc.perform(get("/facturas/"+id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.estado").value("PAGADA"))
            .andExpect(jsonPath("$._links.pago.href").value("http://localhost/pagos/"+response.id()));
        assertThrows(ConflictoNegocioException.class, () -> pagos.registrar(pago(id)));
        mvc.perform(patch("/facturas/"+id+"/estado").contentType("application/json")
            .content("{\"estado\":\"ANULADA\"}")).andExpect(status().isConflict());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM pagos WHERE factura_id=?", Integer.class, id));
    }

    @Test void emisionLeeJsonYDevuelveLocation() throws Exception {
        mvc.perform(post("/facturas").contentType("application/json")
            .content("{\"contratoId\":9001,\"periodo\":\"2026-11\"}"))
            .andExpect(status().isCreated()).andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.importe").value(250000));
    }

    @Test void mensualDuplicadaSeRechazaPeroAnuladaPermiteReemplazo() throws Exception {
        long id = emitirMensual();
        assertThrows(ConflictoNegocioException.class, this::emitirMensual);
        mvc.perform(patch("/facturas/"+id+"/estado").contentType("application/json")
            .content("{\"estado\":\"ANULADA\"}")).andExpect(status().isOk());
        assertThrows(ConflictoNegocioException.class, () -> pagos.registrar(pago(id)));
        long nueva = emitirMensual();
        assertNotEquals(id,nueva);
        assertEquals("ANULADA", jdbc.queryForObject("SELECT estado FROM facturas WHERE id=?", String.class,id));
    }

    @Test void adicionalesPuedenCompartirPeriodoYNoCambianConElContrato() {
        FacturaRequest r = solicitud("2026-11"); r.setImporte(new BigDecimal("35000.00"));
        long a = facturas.emitir(r).getId(); long b = facturas.emitir(r).getId();
        assertNotEquals(a,b); assertFalse(facturas.obtener(a).isMensual());
        jdbc.update("UPDATE contratos SET importe_mensual=999999 WHERE id=9001");
        assertEquals(0,new BigDecimal("35000").compareTo(facturas.obtener(a).getImporte()));
    }

    @Test void vencimientoCalculadoYFiltrosUsanElMismoReloj() throws Exception {
        FacturaRequest r = solicitud("2026-11"); r.setFechaEmision(java.time.LocalDate.of(2026,11,1));
        r.setFechaVencimiento(java.time.LocalDate.of(2026,11,6));
        long vencida=facturas.emitir(r).getId();
        mvc.perform(get("/facturas/"+vencida)).andExpect(jsonPath("$.estado").value("VENCIDA"));
        assertEquals("PENDIENTE",jdbc.queryForObject("SELECT estado FROM facturas WHERE id=?",String.class,vencida));
        mvc.perform(get("/facturas?estado=VENCIDA")).andExpect(jsonPath("$[0].id").value(vencida));
        mvc.perform(get("/facturas?estado=PENDIENTE")).andExpect(jsonPath("$.length()").value(0));
        pagos.registrar(pago(vencida));
        mvc.perform(get("/facturas?estado=VENCIDA")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void vencidaPersistidaAnteriorSeConsultaYFiltraIgual() throws Exception {
        long id=emitirMensual();
        jdbc.update("UPDATE facturas SET estado='VENCIDA' WHERE id=?",id);
        mvc.perform(get("/facturas/"+id)).andExpect(jsonPath("$.estado").value("VENCIDA"));
        mvc.perform(get("/facturas?estado=VENCIDA")).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/facturas?estado=PENDIENTE")).andExpect(jsonPath("$.length()").value(0));
        pagos.registrar(pago(id));
        assertEquals("PAGADA",jdbc.queryForObject("SELECT estado FROM facturas WHERE id=?",String.class,id));
    }

    @Test void diaInexistenteSeAjustaAlFinDeMes() {
        FacturaRequest r=solicitud("2026-02"); r.setContratoId(9002L);
        r.setFechaEmision(java.time.LocalDate.of(2026,2,1));
        assertEquals(java.time.LocalDate.of(2026,2,28),facturas.emitir(r).getFechaVencimiento());
    }

    @Test void validacionesYEstadosNoPermitidos() throws Exception {
        for(String body:List.of("{}","{\"contratoId\":0,\"periodo\":\"2026-11\"}",
            "{\"contratoId\":9001,\"periodo\":\"2026-13\"}",
            "{\"contratoId\":9001,\"periodo\":\"2026-11\",\"importe\":10.001}")) {
            mvc.perform(post("/facturas").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        long id=emitirMensual();
        mvc.perform(patch("/facturas/"+id+"/estado").contentType("application/json")
            .content("{\"estado\":\"PAGADA\"}")).andExpect(status().isConflict());
        mvc.perform(get("/facturas/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/facturas/0")).andExpect(status().isBadRequest());
        mvc.perform(get("/facturas?periodo=2026-13")).andExpect(status().isBadRequest());
    }

    @Test void contratoInactivoYPeriodoFueraDeVigenciaNoEmiten() throws Exception {
        mvc.perform(post("/facturas").contentType("application/json")
            .content("{\"contratoId\":9001,\"periodo\":\"2029-01\"}")).andExpect(status().isBadRequest());
        jdbc.update("UPDATE contratos SET estado='FINALIZADO' WHERE id=9001");
        mvc.perform(post("/facturas").contentType("application/json")
            .content("{\"contratoId\":9001,\"periodo\":\"2026-11\"}")).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM facturas",Integer.class));
    }

    @Test void dosEmisionesSimultaneasSoloCreanUnaMensual() throws Exception {
        List<String> resultados = competir(() -> { emitirMensual(); return "creada"; },
                                         () -> { emitirMensual(); return "creada"; });
        assertTrue(resultados.contains("creada")); assertTrue(resultados.contains("conflicto"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM facturas",Integer.class));
    }

    @Test void pagarYAnularSimultaneamenteMantienenConsistencia() throws Exception {
        long id=emitirMensual();
        List<String> resultados=competir(() -> {pagos.registrar(pago(id)); return "pagada";},
                                        () -> {facturas.anular(id); return "anulada";});
        assertTrue(resultados.contains("conflicto"));
        String estado=jdbc.queryForObject("SELECT estado FROM facturas WHERE id=?",String.class,id);
        int cantidad=jdbc.queryForObject("SELECT COUNT(*) FROM pagos WHERE factura_id=?",Integer.class,id);
        assertTrue((estado.equals("PAGADA") && cantidad==1) || (estado.equals("ANULADA") && cantidad==0));
    }

    private List<String> competir(Callable<String> a, Callable<String> b) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(2); CountDownLatch inicio=new CountDownLatch(1);
        try {
            Future<String> fa=pool.submit(() -> ejecutar(inicio,a));
            Future<String> fb=pool.submit(() -> ejecutar(inicio,b)); inicio.countDown();
            return List.of(fa.get(15,TimeUnit.SECONDS),fb.get(15,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
    }
    private String ejecutar(CountDownLatch inicio,Callable<String> tarea) throws Exception {
        inicio.await();
        try {return tarea.call();} catch(ConflictoNegocioException e){return "conflicto";}
    }
    private long emitirMensual(){return facturas.emitir(solicitud("2026-11")).getId();}
    private FacturaRequest solicitud(String periodo){
        FacturaRequest r=new FacturaRequest(); r.setContratoId(9001L); r.setPeriodo(periodo); return r;
    }
    private RegistrarPagoRequest pago(long id){
        return new RegistrarPagoRequest(id,null,MedioPago.EFECTIVO,new BigDecimal("250000"),BigDecimal.ZERO);
    }
}
