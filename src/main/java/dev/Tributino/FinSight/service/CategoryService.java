package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.PageResponse;
import dev.Tributino.FinSight.dto.category.CategoryRequest;
import dev.Tributino.FinSight.dto.category.CategoryResponse;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.mapper.CategoryMapper;
import dev.Tributino.FinSight.repository.CategoryRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final CategoryMapper categoryMapper;

    public CategoryService(CategoryRepository categoryRepository, CategoryMapper categoryMapper) {
        this.categoryRepository = categoryRepository;
        this.categoryMapper = categoryMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<CategoryResponse> findAllByUser(User loggedUser, Pageable pageable) {
        return PageResponse.of(
                categoryRepository.findAllAvailableByUser(loggedUser, pageable),
                categoryMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public CategoryResponse findById(Long id, User loggedUser) {
        Category category = findEntityByIdAndUser(id, loggedUser);
        return categoryMapper.toResponse(category);
    }

    Category findEntityByIdAndUser(Long id, User loggedUser) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Category not found"));

        if (category.getUser() != null && !category.getUser().getId().equals(loggedUser.getId())) {
            throw new EntityNotFoundException("Category not found");
        }
        return category;
    }

    @Transactional(readOnly = true)
    public PageResponse<CategoryResponse> findIncomesByUser(User loggedUser, Pageable pageable) {
        return PageResponse.of(
                categoryRepository.findAvailableCategoriesByTypeAndUser(CategoryType.INCOME, loggedUser, pageable),
                categoryMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public PageResponse<CategoryResponse> findExpensesByUser(User loggedUser, Pageable pageable) {
        return PageResponse.of(
                categoryRepository.findAvailableCategoriesByTypeAndUser(CategoryType.EXPENSE, loggedUser, pageable),
                categoryMapper::toResponse);
    }

    @Transactional
    public CategoryResponse createCustomCategory(CategoryRequest categoryRequest, User loggedUser) {
        Category newCategory = new Category(
                categoryRequest.name(),
                categoryRequest.categoryType(),
                loggedUser
        );

        Category savedCategory = categoryRepository.save(newCategory);
        return categoryMapper.toResponse(savedCategory);
    }

    @Transactional
    public CategoryResponse updateCategory(Long categoryId, String newName, User loggedUser) {
        Category category = findEntityByIdAndUser(categoryId, loggedUser);
        category.updateName(newName);
        Category updatedCategory = categoryRepository.save(category);
        return categoryMapper.toResponse(updatedCategory);
    }

    @Transactional
    public void deleteCategory(Long categoryId, User loggedUser) {
        Category category = findEntityByIdAndUser(categoryId, loggedUser);
        category.archive();
    }
}