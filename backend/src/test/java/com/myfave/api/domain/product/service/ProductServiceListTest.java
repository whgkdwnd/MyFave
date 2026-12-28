package com.myfave.api.domain.product.service;

import com.myfave.api.domain.product.dto.response.ProductListResponse;
import com.myfave.api.domain.product.dto.response.ProductResponse;
import com.myfave.api.domain.product.entity.CategoryCode;
import com.myfave.api.domain.product.entity.ConditionCode;
import com.myfave.api.domain.product.entity.Product;
import com.myfave.api.domain.product.entity.ProductImage;
import com.myfave.api.domain.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductServiceListTest {

    @Autowired private ProductService productService;
    @Autowired private EntityManager em;
    @Autowired private EntityManagerFactory emf;

    @Test
    @DisplayName("목록의 쿼리 수는 페이지 크기가 커져도 늘지 않는다 (대표 이미지 N+1 방지)")
    void getProducts_queryCount_doesNotGrowWithPageSize() {
        persistProducts(20, true);

        long small = countQueries(5);
        long large = countQueries(20);

        assertThat(large).isEqualTo(small);
    }

    @Test
    @DisplayName("상품마다 자기 대표 이미지가 붙고, 대표 이미지가 없으면 null이다")
    void getProducts_mapsOwnThumbnail_andNullWithoutMainImage() {
        Product withMain = persistProducts(1, true).get(0);
        Product withoutMain = persistProducts(1, false).get(0);
        em.flush();
        em.clear();

        List<ProductResponse> content = productService.getProducts(CategoryCode.TOP, 0, 20, null).getContent();

        assertThat(thumbnailOf(content, withMain)).isEqualTo("main-" + withMain.getProductId());
        assertThat(thumbnailOf(content, withoutMain)).isNull();
    }

    @Test
    @DisplayName("허용하지 않은 정렬 필드는 오류 대신 최신순으로 처리한다")
    void getProducts_unknownSortField_fallsBackToLatest() {
        persistProducts(3, false);

        assertThat(ids("foo,desc", 20)).isEqualTo(ids("createdAt,desc", 20));
    }

    @Test
    @DisplayName("생성 시각이 같으면 상품 ID 내림차순으로 순서가 고정된다")
    void getProducts_sameCreatedAt_ordersByIdDesc() {
        List<Long> created = persistProducts(3, false).stream().map(Product::getProductId).toList();
        em.flush();
        // 같은 시각 + 물리적 순서를 뒤섞기 위해 가운데 → 처음 → 끝 순으로 갱신
        for (Long id : List.of(created.get(1), created.get(0), created.get(2))) {
            em.createNativeQuery("UPDATE products SET created_at = '2999-01-01T00:00:00Z' WHERE product_id = :id")
                    .setParameter("id", id).executeUpdate();
        }

        assertThat(ids(null, 3)).containsExactly(created.get(2), created.get(1), created.get(0));
    }

    @Test
    @DisplayName("페이지 크기는 최대 100으로 제한한다")
    void getProducts_hugeSize_isCappedAt100() {
        assertThat(productService.getProducts(null, 0, 1_000_000, null).getSize()).isEqualTo(100);
    }

    // ─── 헬퍼 ───────────────────────────────────────────────────────────────

    private static String thumbnailOf(List<ProductResponse> content, Product product) {
        return content.stream()
                .filter(p -> p.getId().equals(product.getProductId()))
                .findFirst().orElseThrow()
                .getThumbnailUrl();
    }

    private List<Long> ids(String sort, int size) {
        return productService.getProducts(CategoryCode.TOP, 0, size, sort).getContent().stream()
                .map(ProductResponse::getId).toList();
    }

    private long countQueries(int size) {
        em.flush();
        em.clear();
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        ProductListResponse response = productService.getProducts(CategoryCode.TOP, 0, size, null);
        assertThat(response.getContent()).hasSize(size);
        return stats.getPrepareStatementCount();
    }

    private List<Product> persistProducts(int count, boolean mainImage) {
        long seq = System.nanoTime() % 100_000_000;
        User user = User.builder().email("list" + seq + "@test.com").password("x").name("목록")
                .nickname("l" + seq).phone("p" + seq).build();
        em.persist(user);
        List<Product> products = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Product product = Product.builder().user(user).productName("상품" + i).price(1000)
                    .conditionCode(ConditionCode.S_GRADE).categoryCode(CategoryCode.TOP).stockQuantity(1).build();
            em.persist(product);
            em.persist(ProductImage.builder().product(product).imageUrl("sub-" + product.getProductId())
                    .sortOrder(2).isMain(false).build());
            if (mainImage) {
                em.persist(ProductImage.builder().product(product).imageUrl("main-" + product.getProductId())
                        .sortOrder(1).isMain(true).build());
            }
            products.add(product);
        }
        return products;
    }
}
