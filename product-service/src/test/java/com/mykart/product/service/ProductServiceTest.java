package com.mykart.product.service;

import com.mykart.common.exception.ResourceNotFoundException;
import com.mykart.product.dto.request.CreateProductRequest;
import com.mykart.product.dto.request.UpdateProductRequest;
import com.mykart.product.entity.Product;
import com.mykart.product.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private EmbeddingService embeddingService;

    private ProductService service;

    @BeforeEach
    void setUp() {
        service = new ProductService(productRepository, mongoTemplate, embeddingService);
    }

    @Test
    void create_savesProductWithEmbeddingAndReturnsResponse() {
        var embedding = List.of(0.1, 0.2);
        when(embeddingService.embedProduct(any())).thenReturn(embedding);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = service.create(
                new CreateProductRequest("Laptop", "Electronics", "Fast", BigDecimal.TEN, "SKU-1", Map.of()),
                "seller-1");

        assertNotNull(response.id());
        assertEquals("seller-1", response.sellerId());
        assertEquals("Laptop", response.name());
        assertEquals("SKU-1", response.skuCode());

        var captor = ArgumentCaptor.forClass(Product.class);
        verify(productRepository).save(captor.capture());
        assertEquals(embedding, captor.getValue().getEmbedding());
    }

    @Test
    void create_succeedsWithNullEmbedding_whenAiDisabled() {
        when(embeddingService.embedProduct(any())).thenReturn(null);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = service.create(
                new CreateProductRequest("Laptop", "Electronics", "Fast", BigDecimal.TEN, "SKU-1", Map.of()),
                "seller-1");

        assertEquals("Laptop", response.name());
        var captor = ArgumentCaptor.forClass(Product.class);
        verify(productRepository).save(captor.capture());
        assertNull(captor.getValue().getEmbedding());
    }

    @Test
    void getById_returnsResponse_whenFound() {
        when(productRepository.findById("p1")).thenReturn(Optional.of(product("p1", "seller-1")));

        var response = service.getById("p1");

        assertEquals("p1", response.id());
        assertEquals("seller-1", response.sellerId());
        assertEquals("Laptop", response.name());
        assertEquals(BigDecimal.TEN, response.price());
    }

    @Test
    void getById_throwsNotFound_whenMissing() {
        when(productRepository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getById("missing"));
    }

    @Test
    void list_mapsPageToPagedResponse() {
        var page = new PageImpl<>(
                List.of(product("p1", "s"), product("p2", "s")), PageRequest.of(0, 2), 5);
        when(productRepository.findAll(any(Pageable.class))).thenReturn(page);

        var response = service.list(0, 2);

        assertEquals(2, response.content().size());
        assertEquals("p1", response.content().get(0).id());
        assertEquals(0, response.page());
        assertEquals(2, response.size());
        assertEquals(5, response.totalElements());
        assertEquals(3, response.totalPages());
        assertFalse(response.last());

        var captor = ArgumentCaptor.forClass(Pageable.class);
        verify(productRepository).findAll(captor.capture());
        assertEquals(0, captor.getValue().getPageNumber());
        assertEquals(2, captor.getValue().getPageSize());
    }

    @Test
    void search_mapsMongoResults() {
        when(mongoTemplate.find(any(Query.class), eq(Product.class)))
                .thenReturn(List.of(product("p1", "s")));

        var results = service.search("laptop");

        assertEquals(1, results.size());
        assertEquals("p1", results.get(0).id());
    }

    @Test
    void search_returnsEmpty_whenNoMatches() {
        when(mongoTemplate.find(any(Query.class), eq(Product.class))).thenReturn(Collections.emptyList());

        assertTrue(service.search("nothing").isEmpty());
    }

    @Test
    void update_appliesOnlyNonNullFields() {
        var existing = product("p1", "seller-1");
        var oldUpdatedAt = existing.getUpdatedAt();
        var embedding = List.of(0.5);
        when(productRepository.findById("p1")).thenReturn(Optional.of(existing));
        when(embeddingService.embedProduct(existing)).thenReturn(embedding);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = service.update("p1", new UpdateProductRequest("New", null, null, null, null), "seller-1");

        assertEquals("New", response.name());
        assertEquals("Electronics", response.category());
        assertEquals("Fast", response.description());
        assertEquals(BigDecimal.TEN, response.price());
        assertTrue(response.updatedAt().isAfter(oldUpdatedAt));

        var captor = ArgumentCaptor.forClass(Product.class);
        verify(productRepository).save(captor.capture());
        assertEquals(embedding, captor.getValue().getEmbedding());
    }

    @Test
    void update_appliesAllFields() {
        when(productRepository.findById("p1")).thenReturn(Optional.of(product("p1", "seller-1")));
        when(embeddingService.embedProduct(any())).thenReturn(null);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = service.update("p1",
                new UpdateProductRequest("N", "C", "D", BigDecimal.ONE, Map.of("k", "v")), "seller-1");

        assertEquals("N", response.name());
        assertEquals("C", response.category());
        assertEquals("D", response.description());
        assertEquals(BigDecimal.ONE, response.price());
        assertEquals(Map.of("k", "v"), response.specs());
    }

    @Test
    void update_throwsIllegalArgument_whenNotOwner() {
        when(productRepository.findById("p1")).thenReturn(Optional.of(product("p1", "seller-1")));

        var ex = assertThrows(IllegalArgumentException.class,
                () -> service.update("p1", new UpdateProductRequest("New", null, null, null, null), "other"));

        assertEquals("You do not own this product", ex.getMessage());
        verify(productRepository, never()).save(any());
    }

    @Test
    void update_throwsNotFound_whenMissing() {
        when(productRepository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> service.update("missing", new UpdateProductRequest("New", null, null, null, null), "seller-1"));
        verify(productRepository, never()).save(any());
    }

    @Test
    void delete_removesProduct_whenOwner() {
        var existing = product("p1", "seller-1");
        when(productRepository.findById("p1")).thenReturn(Optional.of(existing));

        service.delete("p1", "seller-1");

        verify(productRepository).delete(existing);
    }

    @Test
    void delete_throwsIllegalArgument_whenNotOwner() {
        when(productRepository.findById("p1")).thenReturn(Optional.of(product("p1", "seller-1")));

        assertThrows(IllegalArgumentException.class, () -> service.delete("p1", "other"));
        verify(productRepository, never()).delete(any(Product.class));
    }

    @Test
    void delete_throwsNotFound_whenMissing() {
        when(productRepository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.delete("missing", "seller-1"));
        verify(productRepository, never()).delete(any(Product.class));
    }

    private Product product(String id, String sellerId) {
        var product = new Product();
        product.setId(id);
        product.setSellerId(sellerId);
        product.setName("Laptop");
        product.setCategory("Electronics");
        product.setDescription("Fast");
        product.setPrice(BigDecimal.TEN);
        product.setSkuCode("SKU-1");
        product.setSpecs(Map.of());
        product.setCreatedAt(Instant.parse("2020-01-01T00:00:00Z"));
        product.setUpdatedAt(Instant.parse("2020-01-01T00:00:00Z"));
        return product;
    }
}
