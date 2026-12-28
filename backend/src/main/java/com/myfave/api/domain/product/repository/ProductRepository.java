package com.myfave.api.domain.product.repository;

import com.myfave.api.domain.product.entity.CategoryCode;
import com.myfave.api.domain.product.entity.Product;
import com.myfave.api.domain.user.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    // 인플루언서가 등록한 상품 목록
    List<Product> findByUser(User user);

    // 판매 중인 상품만 (품절 제외)
    List<Product> findByIsSoldoutFalse();

    // 카테고리별 조회
    List<Product> findByCategoryCodeAndIsSoldoutFalse(CategoryCode categoryCode);

    // 상품 목록 조회 (Soft Delete 제외, 전체 카테고리)
    Page<Product> findByDeletedAtIsNull(Pageable pageable);

    // 상품 목록 조회 (Soft Delete 제외, 특정 카테고리)
    Page<Product> findByCategoryCodeAndDeletedAtIsNull(CategoryCode categoryCode, Pageable pageable);

    // 커서(키셋) 목록 — (생성 시각, ID)가 기준보다 뒤인 상품을 최신순으로 limit개
    // OFFSET·COUNT가 없어 몇 번째 페이지든 인덱스에서 limit개만 읽는다 (idx_products_latest)
    // 행 비교 (a, b) < (x, y)를 인덱스 시작점으로 쓰기 위해 네이티브 쿼리 사용
    @Query(value = "SELECT * FROM products WHERE deleted_at IS NULL "
            + "AND (created_at, product_id) < (:createdAt, :productId) "
            + "ORDER BY created_at DESC, product_id DESC LIMIT :limit", nativeQuery = true)
    List<Product> findLatestBefore(@Param("createdAt") ZonedDateTime createdAt,
                                   @Param("productId") Long productId, @Param("limit") int limit);

    // 위와 같고 카테고리만 한정 (idx_products_category_latest)
    @Query(value = "SELECT * FROM products WHERE deleted_at IS NULL AND category_code = :categoryCode "
            + "AND (created_at, product_id) < (:createdAt, :productId) "
            + "ORDER BY created_at DESC, product_id DESC LIMIT :limit", nativeQuery = true)
    List<Product> findLatestBeforeInCategory(@Param("categoryCode") String categoryCode,
                                             @Param("createdAt") ZonedDateTime createdAt,
                                             @Param("productId") Long productId, @Param("limit") int limit);

    // 커서 상품의 생성 시각 — 페이지를 넘기는 사이 삭제된 상품도 기준점으로 쓸 수 있게 삭제 여부는 보지 않는다
    @Query("SELECT p.createdAt FROM Product p WHERE p.productId = :id")
    Optional<ZonedDateTime> findCreatedAtById(@Param("id") Long id);

    // 상품 상세 조회 (Soft Delete 제외)
    Optional<Product> findByProductIdAndDeletedAtIsNull(Long productId);

    // 재고 차감용 - PESSIMISTIC_WRITE 락. 매진 경쟁(시나리오 D) over-selling 방지.
    // 데드락 회피를 위해 product_id ASC 정렬 후 사용(여러 상품 동시 처리 시).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.productId = :productId and p.deletedAt is null")
    Optional<Product> findByIdForUpdate(@Param("productId") Long productId);

    // myfave.stock.snapshot: 부하테스트 시드 상품(reset.sql 기준 productId 1~10) 재고 합계 Gauge용
    @Query("select coalesce(sum(p.stockQuantity), 0) from Product p where p.productId in :productIds")
    long sumStockQuantityByProductIds(@Param("productIds") List<Long> productIds);

    // 조회수 write-back — 누적 delta를 한 번에 더함 (엔티티 미로딩, 행 단위 +)
    // soft-delete 행 제외 — flush 전 삭제된 상품 누적 방지
    @Modifying
    @Query("UPDATE Product p SET p.viewCount = p.viewCount + :delta WHERE p.productId = :id AND p.deletedAt is null")
    int addViewCount(@Param("id") Long id, @Param("delta") long delta);

    // 조회수 단건 조회 — 엔티티 미로딩 (없거나 삭제 시 null)
    @Query("SELECT p.viewCount FROM Product p WHERE p.productId = :id AND p.deletedAt is null")
    Long findViewCountById(@Param("id") Long id);

    // 활성 상품 존재 여부 — 조회수 증가·좋아요 토글 전 유령/삭제 상품 차단용
    boolean existsByProductIdAndDeletedAtIsNull(Long productId);

    // 좋아요 수 비정규화 카운터 갱신 — 토글 트랜잭션에서 원자적 +1/-1
    @Modifying
    @Query("UPDATE Product p SET p.likeCount = p.likeCount + :delta WHERE p.productId = :id")
    int addLikeCount(@Param("id") Long id, @Param("delta") long delta);

    // 좋아요 수 단건 조회 — 엔티티 미로딩 (없으면 null)
    @Query("SELECT p.likeCount FROM Product p WHERE p.productId = :id")
    Long findLikeCountById(@Param("id") Long id);
}
