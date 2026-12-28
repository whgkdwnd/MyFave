package com.myfave.api.domain.product.service;

import com.myfave.api.domain.product.dto.response.ProductResponse;
import com.myfave.api.domain.product.entity.CategoryCode;
import com.myfave.api.domain.product.entity.ConditionCode;
import com.myfave.api.domain.product.entity.Product;
import com.myfave.api.domain.user.entity.User;
import com.myfave.api.global.common.CursorResponse;
import com.myfave.api.global.error.CustomException;
import com.myfave.api.global.error.ErrorCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductServiceCursorTest {

    @Autowired private ProductService productService;
    @Autowired private EntityManager em;

    // 최신순으로 정렬된 상품 ID 25개. 7개씩 생성 시각이 같아 페이지 경계(10, 20)가 동률 구간에 걸린다
    private final List<Long> latestFirst = new ArrayList<>();

    @BeforeEach
    void setUp() {
        // 다른 테스트가 남긴 상품과 섞이지 않게 숨긴다 (트랜잭션 롤백으로 원복)
        em.createNativeQuery("UPDATE products SET deleted_at = now() WHERE deleted_at IS NULL").executeUpdate();
        long seq = System.nanoTime() % 100_000_000;
        User user = User.builder().email("cur" + seq + "@test.com").password("x").name("커서")
                .nickname("c" + seq).phone("q" + seq).build();
        em.persist(user);
        for (int i = 0; i < 25; i++) {
            Product product = Product.builder().user(user).productName("상품" + i).price(1000)
                    .conditionCode(ConditionCode.S_GRADE)
                    .categoryCode(i % 2 == 0 ? CategoryCode.TOP : CategoryCode.BOTTOM).stockQuantity(1).build();
            em.persist(product);
            em.flush();
            em.createNativeQuery("UPDATE products SET created_at = TIMESTAMPTZ '2026-01-01 00:00:00.123456Z' "
                            + "+ make_interval(mins => :m) WHERE product_id = :id")
                    .setParameter("m", i / 7).setParameter("id", product.getProductId()).executeUpdate();
            latestFirst.add(0, product.getProductId());
        }
        em.clear();
    }

    @Test
    @DisplayName("끝까지 넘기면 중복·누락 없이 기존 목록과 같은 순서다")
    void cursor_walk_matchesOffsetOrder_withoutDuplicatesOrGaps() {
        List<Long> walked = new ArrayList<>();
        Long cursor = null;
        CursorResponse<ProductResponse> page;
        do {
            page = productService.getProductsByCursor(null, cursor, 10);
            walked.addAll(ids(page));
            cursor = page.getNextCursor();
        } while (page.isHasNext());

        List<Long> offsetOrder = productService.getProducts(null, 0, 100, null).getContent().stream()
                .map(ProductResponse::getId).toList();
        assertThat(walked).isEqualTo(latestFirst).isEqualTo(offsetOrder);
    }

    @Test
    @DisplayName("커서로 쓴 상품이 삭제돼도 그다음 상품부터 이어진다")
    void cursor_deletedAnchor_stillReturnsNextPage() {
        Long cursor = productService.getProductsByCursor(null, null, 10).getNextCursor();
        em.createNativeQuery("UPDATE products SET deleted_at = now() WHERE product_id = :id")
                .setParameter("id", cursor).executeUpdate();
        em.clear();

        assertThat(ids(productService.getProductsByCursor(null, cursor, 10))).isEqualTo(latestFirst.subList(10, 20));
    }

    @Test
    @DisplayName("마지막 페이지는 hasNext=false, nextCursor=null이다")
    void cursor_lastPage_hasNextFalse_andNullCursor() {
        CursorResponse<ProductResponse> page = productService.getProductsByCursor(null, null, 25);

        assertThat(page.getItems()).hasSize(25);
        assertThat(page.isHasNext()).isFalse();
        assertThat(page.getNextCursor()).isNull();
    }

    @Test
    @DisplayName("존재하지 않는 커서는 COMMON_INVALID_INPUT")
    void cursor_unknownId_throwsInvalidInput() {
        assertThatThrownBy(() -> productService.getProductsByCursor(null, Long.MAX_VALUE, 10))
                .isInstanceOf(CustomException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.COMMON_INVALID_INPUT);
    }

    @Test
    @DisplayName("카테고리를 지정하면 다음 페이지도 그 카테고리만 나온다 (ALL은 전체)")
    void cursor_category_returnsOnlyThatCategory() {
        CursorResponse<ProductResponse> first = productService.getProductsByCursor(CategoryCode.TOP, null, 7);
        CursorResponse<ProductResponse> second =
                productService.getProductsByCursor(CategoryCode.TOP, first.getNextCursor(), 7);

        assertThat(first.getItems()).hasSize(7);
        assertThat(second.getItems()).hasSize(6);
        assertThat(second.isHasNext()).isFalse();
        assertThat(first.getItems()).allMatch(p -> p.getCategoryCode() == CategoryCode.TOP);
        assertThat(second.getItems()).allMatch(p -> p.getCategoryCode() == CategoryCode.TOP);
        assertThat(productService.getProductsByCursor(CategoryCode.ALL, null, 100).getItems()).hasSize(25);
    }

    private static List<Long> ids(CursorResponse<ProductResponse> page) {
        return page.getItems().stream().map(ProductResponse::getId).toList();
    }
}
