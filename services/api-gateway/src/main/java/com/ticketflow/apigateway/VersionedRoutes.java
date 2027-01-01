package com.ticketflow.apigateway;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * TP3 : les routes du dépôt Git de configuration priment. Spring remplace une liste en entier, donc un dépôt
 * qui ne déclare que « customer-service » effacerait toutes les autres routes. Celles de gateway-routes.yml
 * que Git ne redéfinit pas (même id) sont donc gardées en secours, et évaluées après celles de Git.
 */
@Component
class VersionedRoutes implements RouteDefinitionLocator {
    private static final Logger LOG = LoggerFactory.getLogger(VersionedRoutes.class);
    private static final String FILE = "gateway-routes.yml";
    private static final int AFTER_GIT = 1000;

    private final List<RouteDefinition> missing;

    VersionedRoutes(GatewayProperties active, Environment environment) throws IOException {
        var file = new YamlPropertySourceLoader().load(FILE, new ClassPathResource(FILE));
        var versioned = new Binder(ConfigurationPropertySources.from(file), new PropertySourcesPlaceholdersResolver(environment))
                .bind(GatewayProperties.PREFIX + ".routes", Bindable.listOf(RouteDefinition.class)).orElse(List.of());
        Set<String> declared = active.getRoutes().stream().map(RouteDefinition::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        missing = versioned.stream().filter(route -> !declared.contains(route.getId())).toList();
        missing.forEach(route -> route.setOrder(route.getOrder() + AFTER_GIT));
        LOG.info("Routes actives : {} ; routes de secours ({}) : {}", declared, FILE,
                missing.stream().map(RouteDefinition::getId).toList());
    }

    @Override
    public Flux<RouteDefinition> getRouteDefinitions() {
        return Flux.fromIterable(missing);
    }
}
