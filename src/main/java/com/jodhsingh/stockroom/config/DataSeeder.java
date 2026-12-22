package com.jodhsingh.stockroom.config;

import com.jodhsingh.stockroom.domain.Product;
import com.jodhsingh.stockroom.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** Seeds a small sample catalogue on first run so the API can be tried immediately. */
@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final ProductRepository productRepository;

    public DataSeeder(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Override
    public void run(String... args) {
        if (productRepository.count() > 0) {
            return;
        }
        List<Product> sample = List.of(
                new Product("KB-100", "Mechanical Keyboard", "Hot-swappable switches, aluminium frame",
                        new BigDecimal("79.99"), 25),
                new Product("MS-200", "Wireless Mouse", "2.4 GHz wireless, silent switches",
                        new BigDecimal("29.99"), 60),
                new Product("MN-300", "Monitor Stand", "Adjustable height, cable tray",
                        new BigDecimal("49.50"), 15),
                new Product("NB-400", "Notebook (Pack of 3)", "A5 dotted notebooks, 192 pages each",
                        new BigDecimal("12.99"), 120),
                new Product("CH-500", "Desk Chair", "Mesh back, lumbar support",
                        new BigDecimal("199.00"), 8));
        productRepository.saveAll(sample);
        log.info("Seeded {} sample products", sample.size());
    }
}
