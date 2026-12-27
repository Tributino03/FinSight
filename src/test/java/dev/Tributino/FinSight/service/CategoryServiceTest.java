package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.category.CategoryRequest;
import dev.Tributino.FinSight.dto.category.CategoryResponse;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.mapper.CategoryMapper;
import dev.Tributino.FinSight.repository.CategoryRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CategoryService Ownership Tests")
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private CategoryMapper categoryMapper;

    @InjectMocks
    private CategoryService categoryService;

    private User owner;
    private User attacker;
    private Category ownerCategory;
    private Category defaultCategory;
    private Category attackerCategory;
    private Pageable pageable;

    @BeforeEach
    void setUp() {
        owner = mock(User.class);
        attacker = mock(User.class);
        pageable = mock(Pageable.class);

        lenient().when(owner.getId()).thenReturn(1L);
        lenient().when(attacker.getId()).thenReturn(2L);

        ownerCategory = mock(Category.class);
        defaultCategory = mock(Category.class);
        attackerCategory = mock(Category.class);

        lenient().when(ownerCategory.getUser()).thenReturn(owner);
        lenient().when(defaultCategory.getUser()).thenReturn(null);
        lenient().when(attackerCategory.getUser()).thenReturn(attacker);
    }

    @Nested
    @DisplayName("findAllByUser")
    class FindAllByUser {

        @Test
        @DisplayName("should return both owner categories and default system categories")
        void shouldReturnOwnerAndDefaultCategories() {
            CategoryResponse defaultResponse = mock(CategoryResponse.class);
            CategoryResponse ownerResponse = mock(CategoryResponse.class);

            Page<Category> availableCategories = new PageImpl<>(List.of(defaultCategory, ownerCategory));

            when(categoryRepository.findAllAvailableByUser(owner, pageable)).thenReturn(availableCategories);
            when(categoryMapper.toResponse(defaultCategory)).thenReturn(defaultResponse);
            when(categoryMapper.toResponse(ownerCategory)).thenReturn(ownerResponse);

            List<CategoryResponse> result = categoryService.findAllByUser(owner, pageable).content();

            assertThat(result).hasSize(2).containsExactly(defaultResponse, ownerResponse);
            verify(categoryRepository).findAllAvailableByUser(owner, pageable);
        }
    }

    @Nested
    @DisplayName("findById")
    class FindById {

        @Test
        @DisplayName("should return category when user is the owner")
        void shouldReturnCategoryWhenUserIsOwner() {
            CategoryResponse response = mock(CategoryResponse.class);

            when(categoryRepository.findById(10L)).thenReturn(Optional.of(ownerCategory));
            when(categoryMapper.toResponse(ownerCategory)).thenReturn(response);

            CategoryResponse result = categoryService.findById(10L, owner);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(categoryRepository).findById(10L);
            verify(categoryMapper).toResponse(ownerCategory);
        }

        @Test
        @DisplayName("should return category when category is a default system category")
        void shouldReturnCategoryWhenCategoryIsDefault() {
            CategoryResponse response = mock(CategoryResponse.class);

            when(categoryRepository.findById(10L)).thenReturn(Optional.of(defaultCategory));
            when(categoryMapper.toResponse(defaultCategory)).thenReturn(response);

            CategoryResponse result = categoryService.findById(10L, owner);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(categoryRepository).findById(10L);
            verify(categoryMapper).toResponse(defaultCategory);
        }

        @Test
        @DisplayName("should answer 'not found' when category belongs to another user")
        void shouldThrowNotFoundWhenCategoryBelongsToAnotherUser() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.of(ownerCategory));

            assertThatThrownBy(() -> categoryService.findById(10L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Category not found");

            verify(categoryMapper, never()).toResponse(any());
        }

        @Test
        @DisplayName("should answer the same 'not found' when the category does not exist")
        void shouldThrowNotFoundWhenCategoryDoesNotExist() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> categoryService.findById(10L, owner))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Category not found");
        }
    }

    @Nested
    @DisplayName("findIncomesByUser")
    class FindIncomesByUser {

        @Test
        @DisplayName("should return available income categories for logged user")
        void shouldReturnAvailableIncomeCategories() {
            CategoryResponse response = mock(CategoryResponse.class);

            when(categoryRepository.findAvailableCategoriesByTypeAndUser(CategoryType.INCOME, owner, pageable))
                    .thenReturn(new PageImpl<>(List.of(ownerCategory)));
            when(categoryMapper.toResponse(ownerCategory)).thenReturn(response);

            List<CategoryResponse> result = categoryService.findIncomesByUser(owner, pageable).content();

            assertThat(result).hasSize(1).contains(response);
            verify(categoryRepository).findAvailableCategoriesByTypeAndUser(CategoryType.INCOME, owner, pageable);
        }
    }

    @Nested
    @DisplayName("findExpensesByUser")
    class FindExpensesByUser {

        @Test
        @DisplayName("should return available expense categories for logged user")
        void shouldReturnAvailableExpenseCategories() {
            CategoryResponse response = mock(CategoryResponse.class);

            when(categoryRepository.findAvailableCategoriesByTypeAndUser(CategoryType.EXPENSE, owner, pageable))
                    .thenReturn(new PageImpl<>(List.of(ownerCategory)));
            when(categoryMapper.toResponse(ownerCategory)).thenReturn(response);

            List<CategoryResponse> result = categoryService.findExpensesByUser(owner, pageable).content();

            assertThat(result).hasSize(1).contains(response);
            verify(categoryRepository).findAvailableCategoriesByTypeAndUser(CategoryType.EXPENSE, owner, pageable);
        }
    }

    @Nested
    @DisplayName("createCustomCategory")
    class CreateCustomCategory {

        @Test
        @DisplayName("should create category attached to logged user")
        void shouldCreateCategoryAttachedToLoggedUser() {
            CategoryRequest request = new CategoryRequest("Freelance", CategoryType.INCOME);
            CategoryResponse response = mock(CategoryResponse.class);

            when(categoryRepository.save(any(Category.class))).thenReturn(ownerCategory);
            when(categoryMapper.toResponse(ownerCategory)).thenReturn(response);

            CategoryResponse result = categoryService.createCustomCategory(request, owner);

            assertThat(result).isEqualTo(response);
            verify(categoryRepository).save(any(Category.class));
            verify(categoryMapper).toResponse(ownerCategory);
        }
    }

    @Nested
    @DisplayName("updateCategory")
    class UpdateCategory {

        @Test
        @DisplayName("should update category name when user is the owner")
        void shouldUpdateCategoryWhenUserIsOwner() {
            String newName = "Updated Groceries";
            CategoryResponse response = mock(CategoryResponse.class);

            when(categoryRepository.findById(10L)).thenReturn(Optional.of(ownerCategory));
            when(categoryRepository.save(ownerCategory)).thenReturn(ownerCategory);
            when(categoryMapper.toResponse(ownerCategory)).thenReturn(response);

            CategoryResponse result = categoryService.updateCategory(10L, newName, owner);

            assertThat(result).isEqualTo(response);
            verify(ownerCategory).updateName(newName);
            verify(categoryRepository).save(ownerCategory);
        }

        @Test
        @DisplayName("should answer 'not found' and change nothing when updating category of another user")
        void shouldThrowNotFoundWhenUpdatingCategoryOfAnotherUser() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.of(ownerCategory));

            assertThatThrownBy(() -> categoryService.updateCategory(10L, "New Name", attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Category not found");

            verify(ownerCategory, never()).updateName(anyString());
            verify(categoryRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw IllegalArgumentException when attempting to update default system category")
        void shouldThrowIllegalArgumentExceptionWhenUpdatingDefaultCategory() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.of(defaultCategory));

            doThrow(new IllegalArgumentException("You cannot modify or delete the system's default categories."))
                    .when(defaultCategory).updateName(anyString());

            assertThatThrownBy(() -> categoryService.updateCategory(10L, "New Name", owner))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("You cannot modify or delete the system's default categories.");

            verify(defaultCategory).updateName(anyString());
            verify(categoryRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("deleteCategory")
    class DeleteCategory {

        @Test
        @DisplayName("should archive category when user is the owner")
        void shouldArchiveCategoryWhenUserIsOwner() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.of(ownerCategory));

            categoryService.deleteCategory(10L, owner);

            verify(ownerCategory).archive();
        }

        @Test
        @DisplayName("should answer 'not found' and archive nothing when deleting category of another user")
        void shouldThrowNotFoundWhenDeletingCategoryOfAnotherUser() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.of(ownerCategory));

            assertThatThrownBy(() -> categoryService.deleteCategory(10L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Category not found");

            verify(ownerCategory, never()).archive();
            verify(categoryRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw IllegalArgumentException when attempting to delete default system category")
        void shouldThrowIllegalArgumentExceptionWhenDeletingDefaultCategory() {
            when(categoryRepository.findById(10L)).thenReturn(Optional.of(defaultCategory));

            doThrow(new IllegalArgumentException("You cannot modify or delete the system's default categories."))
                    .when(defaultCategory).archive();

            assertThatThrownBy(() -> categoryService.deleteCategory(10L, owner))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("You cannot modify or delete the system's default categories.");

            verify(defaultCategory).archive();
            verify(categoryRepository, never()).save(any());
        }
    }
}