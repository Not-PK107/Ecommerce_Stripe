package com.example.ecommerce.service;

import com.example.ecommerce.model.Product;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;

@Service
public class ProductService {

    static final long DEFAULT_CACHE_TTL_NANOS = Duration.ofSeconds(60).toNanos();

    private final ProductRepository productRepository;
    private final LongSupplier nanoClock;
    private final long cacheTtlNanos;
    private final Object cacheLock = new Object();
    private volatile CachedProducts cachedProducts;

    @Autowired
    public ProductService(ProductRepository productRepository) {
        this(productRepository, System::nanoTime, DEFAULT_CACHE_TTL_NANOS);
    }

    public ProductService(ProductRepository productRepository, LongSupplier nanoClock, long cacheTtlNanos) {
        this.productRepository = productRepository;
        this.nanoClock = nanoClock;
        this.cacheTtlNanos = Math.max(0L, cacheTtlNanos);
    }

    public Product addProduct(Product product) {
        Product saved = productRepository.save(product);
        invalidateCache();
        return saved;
    }

    public List<Product> getAllProducts() {
        if (cacheTtlNanos <= 0L) {
            return productRepository.findAll();
        }
        long now = nanoClock.getAsLong();
        CachedProducts snapshot = cachedProducts;
        if (snapshot != null && (now - snapshot.loadedAtNanos()) < cacheTtlNanos) {
            return snapshot.products();
        }
        synchronized (cacheLock) {
            now = nanoClock.getAsLong();
            snapshot = cachedProducts;
            if (snapshot != null && (now - snapshot.loadedAtNanos()) < cacheTtlNanos) {
                return snapshot.products();
            }
            List<Product> fresh = List.copyOf(productRepository.findAll());
            cachedProducts = new CachedProducts(fresh, nanoClock.getAsLong());
            return fresh;
        }
    }

    public void invalidateCache() {
        cachedProducts = null;
    }

    public Product getProductById(String productId) {
        return productRepository.findById(productId);
    }

    public Product getActiveProductOrThrow(String productId) {
        Product product = getProductById(productId);
        if (product == null) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        }
        return product;
    }

    public Product updateProduct(String productId, Product updatedProduct) {
        Product existing = getActiveProductOrThrow(productId);
        existing.setProdName(updatedProduct.getProdName());
        existing.setProdDescription(updatedProduct.getProdDescription());
        existing.setProdPrice(updatedProduct.getProdPrice());
        existing.setProdQuantity(updatedProduct.getProdQuantity());
        existing.setProdImage(updatedProduct.getProdImage());
        existing.setProdCategory(updatedProduct.getProdCategory());
        Product updated = productRepository.update(existing);
        invalidateCache();
        return updated;
    }

    public synchronized Product deductStock(String productId, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity to deduct must be greater than zero");
        }
        Product existing = getActiveProductOrThrow(productId);
        int currentQty = existing.getProdQuantity();
        int newQty = Math.max(0, currentQty - quantity);
        existing.setProdQuantity(newQty);
        Product updated = productRepository.update(existing);
        invalidateCache();
        return updated;
    }

    public synchronized Product restoreStock(String productId, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity to restore must be greater than zero");
        }
        Product existing = getActiveProductOrThrow(productId);
        existing.setProdQuantity(Math.addExact(existing.getProdQuantity(), quantity));
        Product updated = productRepository.update(existing);
        invalidateCache();
        return updated;
    }

    public boolean deleteProduct(String productId) {
        boolean deleted = productRepository.deleteById(productId);
        if (deleted) {
            invalidateCache();
        }
        return deleted;
    }

    private record CachedProducts(List<Product> products, long loadedAtNanos) {
    }
}