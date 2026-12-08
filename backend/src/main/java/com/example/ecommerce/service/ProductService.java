package com.example.ecommerce.service;

import com.example.ecommerce.model.Product;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.repository.ProductRepository;
import com.zc.common.ZCProject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

@Service
public class ProductService {

    private static final Logger logger = LoggerFactory.getLogger(ProductService.class);
    static final long DEFAULT_CACHE_TTL_NANOS = Duration.ofSeconds(60).toNanos();

    private final ProductRepository productRepository;
    private final LongSupplier nanoClock;
    private final long cacheTtlNanos;
    private final boolean backgroundRefreshAllowed;
    private final Object cacheLock = new Object();
    private final AtomicBoolean refreshInProgress = new AtomicBoolean(false);
    private final AtomicLong cacheEpoch = new AtomicLong(0);
    private volatile CachedProducts cachedProducts;

    @Autowired
    public ProductService(
            ProductRepository productRepository,
            ObjectProvider<ZCProject> zcProjectProvider,
            @Value("${app.catalyst.enabled:false}") boolean catalystEnabled) {
        this(
                productRepository,
                System::nanoTime,
                DEFAULT_CACHE_TTL_NANOS,
                !catalystEnabled || zcProjectProvider.getIfAvailable() != null);
    }

    public ProductService(ProductRepository productRepository) {
        this(productRepository, System::nanoTime, DEFAULT_CACHE_TTL_NANOS, true);
    }

    public ProductService(ProductRepository productRepository, LongSupplier nanoClock, long cacheTtlNanos) {
        this(productRepository, nanoClock, cacheTtlNanos, true);
    }

    public ProductService(
            ProductRepository productRepository,
            LongSupplier nanoClock,
            long cacheTtlNanos,
            boolean backgroundRefreshAllowed) {
        this.productRepository = productRepository;
        this.nanoClock = nanoClock;
        this.cacheTtlNanos = Math.max(0L, cacheTtlNanos);
        this.backgroundRefreshAllowed = backgroundRefreshAllowed;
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
        if (snapshot != null) {
            long ageNanos = now - snapshot.loadedAtNanos();
            if (ageNanos < cacheTtlNanos) {
                if (logger.isDebugEnabled()) {
                    logger.debug("ProductService.getAllProducts: cache HIT ({} items, age={} ms)",
                            snapshot.products().size(), ageNanos / 1_000_000.0);
                }
                return snapshot.products();
            }
            if (backgroundRefreshAllowed) {
                triggerBackgroundRefresh();
                if (logger.isDebugEnabled()) {
                    logger.debug("ProductService.getAllProducts: stale HIT ({} items, age={} ms), background refresh triggered",
                            snapshot.products().size(), ageNanos / 1_000_000.0);
                }
                return snapshot.products();
            }
        }
        long lockStartNanos = System.nanoTime();
        synchronized (cacheLock) {
            now = nanoClock.getAsLong();
            snapshot = cachedProducts;
            if (snapshot != null && (now - snapshot.loadedAtNanos()) < cacheTtlNanos) {
                if (logger.isDebugEnabled()) {
                    logger.debug("ProductService.getAllProducts: cache HIT after lock wait ({} ms, {} items)",
                            (System.nanoTime() - lockStartNanos) / 1_000_000.0, snapshot.products().size());
                }
                return snapshot.products();
            }
            long repoStartNanos = System.nanoTime();
            List<Product> fresh = List.copyOf(productRepository.findAll());
            cachedProducts = new CachedProducts(fresh, nanoClock.getAsLong());
            if (logger.isDebugEnabled()) {
                logger.debug("ProductService.getAllProducts: cache MISS (lockWait={} ms, repoLoad={} ms, items={})",
                        (repoStartNanos - lockStartNanos) / 1_000_000.0,
                        (System.nanoTime() - repoStartNanos) / 1_000_000.0,
                        fresh.size());
            }
            return fresh;
        }
    }

    private void triggerBackgroundRefresh() {
        if (!refreshInProgress.compareAndSet(false, true)) {
            return;
        }
        long startEpoch = cacheEpoch.get();
        CompletableFuture.runAsync(() -> {
            try {
                long repoStartNanos = System.nanoTime();
                List<Product> fresh = List.copyOf(productRepository.findAll());
                synchronized (cacheLock) {
                    if (cacheEpoch.get() == startEpoch) {
                        cachedProducts = new CachedProducts(fresh, nanoClock.getAsLong());
                    }
                }
                if (logger.isDebugEnabled()) {
                    logger.debug("ProductService background cache refresh completed in {} ms ({} items)",
                            (System.nanoTime() - repoStartNanos) / 1_000_000.0, fresh.size());
                }
            } catch (Exception ex) {
                logger.warn("Background product cache refresh failed; keeping stale cache: {}", ex.getMessage());
            } finally {
                refreshInProgress.set(false);
            }
        });
    }

    public void invalidateCache() {
        cacheEpoch.incrementAndGet();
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