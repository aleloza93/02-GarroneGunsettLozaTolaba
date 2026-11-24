package com.tuti.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.HttpMethod;

import com.jayway.jsonpath.JsonPath;
import com.tuti.daos.Application;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = Application.class,
        properties = "spring.datasource.url=jdbc:h2:mem:guia-test;MODE=MySQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(GuiaFuncionalApiTests.FechaGuia.class)
class GuiaFuncionalApiTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @TestConfiguration
    static class FechaGuia {
        @Bean @Primary Clock relojGuia() {
            return Clock.fixed(Instant.parse("2026-11-24T15:00:00Z"),
                    ZoneId.of("America/Argentina/Buenos_Aires"));
        }
    }

    @DynamicPropertySource
    static void baseAislada(DynamicPropertyRegistry registry) {
        // Esta opcion apunta solo al servidor temporal de pruebas, nunca a la base del TP.
        if (Boolean.getBoolean("guia.mysql")) {
            registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:13307/hogarya_guia_test");
            registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
            registry.add("spring.datasource.username", () -> "root");
            registry.add("spring.datasource.password", () -> "");
        }
    }

    @Test
    void los24CasosDeLaGuiaConservanLaIntegracionYNoEscribenCuandoFallan() throws Exception {
        jdbc.update("INSERT INTO contratos (id,fecha_inicio,duracion_meses,importe_mensual,dia_vencimiento,estado,eliminado) VALUES (9001,'2026-01-01',24,250000,10,'ACTIVO',false)");
        var mapper = JsonMapper.builder().build();
        var casos = mapper.readTree(Files.readString(Path.of("pruebas/guia-24-casos.json"))).get("casos");
        Map<String, String> ids = new HashMap<>();
        int ejecutados = 0;
        for (JsonNode caso : casos) {
            String codigo = caso.get("id").asString();
            if (codigo.equals("S04-01")) {
                // Antes del informe seguimos el paso de preparacion que figura en el Word.
                mvc.perform(patch("/incidentes/" + ids.get("incidenteId") + "/estado")
                        .contentType("application/json").content("{\"estado\":\"EN_PROCESO\"}"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("EN_PROCESO"));
            }
            String endpoint = reemplazar(caso.get("endpoint").asString(), ids);
            var pedido = request(HttpMethod.valueOf(caso.get("metodo").asString()), endpoint);
            if (caso.has("json")) {
                String body = mapper.writeValueAsString(caso.get("json"));
                // Los IDs del JSON son numeros: quitamos las comillas del marcador completo.
                for (var id : ids.entrySet()) body = body.replace("\"{{" + id.getKey() + "}}\"", id.getValue());
                pedido.contentType("application/json").content(body);
            }
            var antes = snapshot();
            var respuesta = mvc.perform(pedido).andReturn().getResponse();
            assertThat(respuesta.getStatus()).as(codigo).isEqualTo(caso.get("status").asInt());
            String body = respuesta.getContentAsString();
            for (var check : caso.get("checks").properties()) {
                Object esperado = mapper.treeToValue(check.getValue(), Object.class);
                Object recibido = JsonPath.read(body, check.getKey());
                if (esperado instanceof Number n && recibido instanceof Number r) {
                    assertThat(r.doubleValue()).as(codigo + check.getKey()).isEqualTo(n.doubleValue());
                } else assertThat(recibido).as(codigo + check.getKey()).isEqualTo(esperado);
            }
            if (respuesta.getStatus() >= 400) assertThat(snapshot()).as(codigo + " sin escrituras").isEqualTo(antes);
            if (caso.has("guardar")) {
                Number id = JsonPath.read(body, "$.id");
                ids.put(caso.get("guardar").asString(), id.toString());
                assertThat(respuesta.getHeader("Location")).endsWith("/" + id);
            }
            ejecutados++;
        }
        assertThat(ejecutados).isEqualTo(24);
        mvc.perform(get("/facturas/" + ids.get("facturaId"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("PAGADA"))
                .andExpect(jsonPath("$.importe").value(250000))
                .andExpect(jsonPath("$._links.pago.href").exists());
        mvc.perform(get("/incidentes/" + ids.get("incidenteId"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RESUELTO"));
        mvc.perform(get("/incidentes/" + ids.get("incidenteId") + "/historial"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM historial_estados_incidente", Long.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pagos", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM informes_resolucion", Long.class)).isEqualTo(1);
    }

    private Map<String, Object> snapshot() {
        // Comparamos filas completas: un error tampoco puede cambiar estados o importes.
        Map<String, Object> filas = new HashMap<>();
        for (String tabla : new String[]{"facturas", "pagos", "incidentes", "informes_resolucion", "historial_estados_incidente"}) {
            filas.put(tabla, jdbc.queryForList("SELECT * FROM " + tabla + " ORDER BY id"));
        }
        return filas;
    }

    private String reemplazar(String texto, Map<String, String> ids) {
        for (var id : ids.entrySet()) texto = texto.replace("{{" + id.getKey() + "}}", id.getValue());
        return texto;
    }
}
