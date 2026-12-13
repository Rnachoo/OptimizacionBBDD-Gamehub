package com.gamehub.ordenes.oracle;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
public class OrdenesOracleConfig {

    @Bean
    OrdenesOracle ordenesOracle(
            ObjectMapper json,
            @Value("${ORDENES_ORACLE_URL:}") String url,
            @Value("${ORDENES_ORACLE_USER:}") String usuario,
            @Value("${ORDENES_ORACLE_PASSWORD:}") String clave
    ) {
        var fuente = new DriverManagerDataSource(url, usuario, clave);
        return new OrdenesOracle(json, new JdbcTemplate(fuente), new JdbcTransactionManager(fuente));
    }
}
