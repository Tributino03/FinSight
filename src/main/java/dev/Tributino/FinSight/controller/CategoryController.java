package dev.Tributino.FinSight.controller;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.PageResponse;
import dev.Tributino.FinSight.dto.category.CategoryRequest;
import dev.Tributino.FinSight.dto.category.CategoryResponse;
import dev.Tributino.FinSight.dto.category.CategoryUpdateRequest;
import dev.Tributino.FinSight.service.CategoryService;
import dev.Tributino.FinSight.validation.AllowedSort;
import dev.Tributino.FinSight.validation.SortScope;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<CategoryResponse>> findAllByUser(
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.CATEGORY)
            @PageableDefault(size = 10, sort = "id") Pageable pageable
    ) {
        return ResponseEntity.ok(categoryService.findAllByUser(loggedUser, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<CategoryResponse> findById(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {
        return ResponseEntity.ok(categoryService.findById(id, loggedUser));
    }

    @GetMapping("/income")
    public ResponseEntity<PageResponse<CategoryResponse>> findIncomesByUser(
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.CATEGORY)
            @PageableDefault(size = 10, sort = "id") Pageable pageable) {
        return ResponseEntity.ok(categoryService.findIncomesByUser(loggedUser, pageable));
    }

    @GetMapping("/expense")
    public ResponseEntity<PageResponse<CategoryResponse>> findExpensesByUser(
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.CATEGORY)
            @PageableDefault(size = 10, sort = "id") Pageable pageable
    ) {
        return ResponseEntity.ok(categoryService.findExpensesByUser(loggedUser, pageable));
    }

    @ApiResponse(responseCode = "201", description = "Categoria criada", useReturnTypeSchema = true)
    @PostMapping
    public ResponseEntity<CategoryResponse> createCustomCategory(
            @Valid @RequestBody CategoryRequest categoryRequest,
            @AuthenticationPrincipal User loggedUser) {

        CategoryResponse createdCategory = categoryService.createCustomCategory(categoryRequest, loggedUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(createdCategory);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<CategoryResponse> updateCategory(
            @PathVariable Long id,
            @Valid @RequestBody CategoryUpdateRequest categoryUpdateRequest,
            @AuthenticationPrincipal User loggedUser) {

        CategoryResponse updateCategory = categoryService.updateCategory(id, categoryUpdateRequest.newName(), loggedUser);
        return ResponseEntity.ok(updateCategory);
    }

    @ApiResponse(responseCode = "204", description = "Categoria arquivada")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCategory(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {

        categoryService.deleteCategory(id, loggedUser);
        return ResponseEntity.noContent().build();
    }
}