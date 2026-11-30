package iuh.fit.laven.service;

import iuh.fit.laven.model.Category;
import iuh.fit.laven.repository.CategoryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@Transactional
public class CategoryService {
    private final CategoryRepository categoryRepository;

    public CategoryService(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public List<Category> findAll(boolean includeInactive) {
        return includeInactive
            ? categoryRepository.findAll()
            : categoryRepository.findByStatusTrueOrderByCategoryNameAsc();
    }

    @Transactional(readOnly = true)
    public List<Category> search(String keyword, String categoryName,
                                 Integer minPackagingCost, Integer maxPackagingCost,
                                 Boolean status, boolean includeInactive) {
        if ((minPackagingCost != null && minPackagingCost < 0)
            || (maxPackagingCost != null && maxPackagingCost < 0)
            || (minPackagingCost != null && maxPackagingCost != null && minPackagingCost > maxPackagingCost)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng phí đóng gói không hợp lệ");
        }

        return categoryRepository.search(
            blank(keyword),
            blank(categoryName),
            minPackagingCost,
            maxPackagingCost,
            status,
            includeInactive
        );
    }

    @Transactional(readOnly = true)
    public Category findById(String id, boolean includeInactive) {
        Category category = categoryRepository.findById(id)
            .orElseThrow(() -> notFound());
        if (!includeInactive && !category.isStatus()) {
            throw notFound();
        }
        return category;
    }

    public Category create(Category category) {
        if (category.getCategoryId() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã danh mục do hệ thống sinh");
        }
        if (categoryRepository.existsByCategoryNameIgnoreCase(category.getCategoryName())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tên danh mục đã tồn tại");
        }

        int maxId = categoryRepository.findMaxCategoryId()
            .filter(id -> id.matches("CAT\\d{3}"))
            .map(id -> Integer.parseInt(id.substring(3)))
            .orElse(0);

        category.setStatus(true);
        category.setImageUrl(iuh.fit.laven.util.ValidationUtil.optionalImageUrl(category.getImageUrl()));
        for (int attempt = 1; attempt <= 5; attempt++) {
            category.setCategoryId("CAT" + String.format("%03d", maxId + attempt));
            if (!categoryRepository.existsById(category.getCategoryId())) {
                try {
                    return categoryRepository.saveAndFlush(category);
                } catch (org.springframework.dao.DataIntegrityViolationException ignored) {
                    // Concurrent create claimed this ID; try next.
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể sinh mã danh mục, vui lòng thử lại");
    }

    public Category update(String id, Category request, Boolean status) {
        Category category = findById(id, true);
        if (!category.getCategoryName().equalsIgnoreCase(request.getCategoryName())
            && categoryRepository.existsByCategoryNameIgnoreCaseAndCategoryIdNot(
                request.getCategoryName(), id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tên danh mục đã tồn tại");
        }

        category.setCategoryName(request.getCategoryName());
        category.setDescription(request.getDescription());
        if (request.getImageUrl() != null) {
            category.setImageUrl(iuh.fit.laven.util.ValidationUtil.optionalImageUrl(request.getImageUrl()));
        }
        category.setPackagingCost(request.getPackagingCost());
        if (status != null) category.setStatus(status);
        return categoryRepository.save(category);
    }

    public Category deactivate(String id) {
        Category category = findById(id, true);
        category.setStatus(false);
        return categoryRepository.save(category);
    }

    private String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Danh mục không tồn tại");
    }
}
