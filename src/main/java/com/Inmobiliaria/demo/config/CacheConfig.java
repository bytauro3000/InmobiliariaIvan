package com.Inmobiliaria.demo.config;

import java.time.Duration;

import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.github.benmanes.caffeine.cache.Caffeine;

@Configuration
public class CacheConfig {

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();

        // Cache general (lotes, contratos, etc.): 10 minutos.
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofMinutes(10)));

        // Dashboard: solo se cachea lo que no tiene refresco manual.
        manager.registerCustomCache("dashboardTotales",
                Caffeine.newBuilder().maximumSize(20).expireAfterWrite(Duration.ofSeconds(60)).build());
        manager.registerCustomCache("dashboardMensual",
                Caffeine.newBuilder().maximumSize(20).expireAfterWrite(Duration.ofMinutes(2)).build());

        return manager;
    }
}
