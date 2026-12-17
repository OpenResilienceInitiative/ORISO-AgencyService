package de.caritas.cob.agencyservice.api.admin.hallink;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import de.caritas.cob.agencyservice.api.model.HalLink.MethodEnum;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SearchResultLinkBuilderTest {

  @ParameterizedTest
  @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
  void nonPositivePageLinksUseTheSameFirstPageAsTheQuery(int page) {
    var links = SearchResultLinkBuilder.getInstance()
        .withPage(page).withPerPage(1).withTotalResults(2).buildSearchResultLinks();

    assertThat(links.getSelf().getHref(),
        is("/agencyadmin/agencies?page=1&perPage=1{&q,excludeDeleted,tenantId}"));
    assertThat(links.getPrevious(), nullValue());
    assertThat(links.getNext().getHref(),
        is("/agencyadmin/agencies?page=2&perPage=1{&q,excludeDeleted,tenantId}"));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
  void nonPositivePageSizeCannotOfferNavigationThroughEmptyPages(int size) {
    var links = SearchResultLinkBuilder.getInstance()
        .withPage(2).withPerPage(size).withTotalResults(50).buildSearchResultLinks();

    assertThat(links.getNext(), nullValue());
    assertThat(links.getPrevious(), nullValue());
  }

  @Test
  void buildSearchResultLinks_Should_returnSearchResultLinks_When_allParametersAreSet() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withKeyword("keyword")
        .withPage(2)
        .withPerPage(20)
        .withTotalResults(50)
        .buildSearchResultLinks();

    assertThat(searchResultLinks, notNullValue());
    assertThat(searchResultLinks.getSelf(), notNullValue());
    assertThat(searchResultLinks.getSelf().getMethod(), is(MethodEnum.GET));
    assertThat(searchResultLinks.getSelf().getHref(),
        is("/agencyadmin/agencies?page=2&perPage=20&q=keyword{&excludeDeleted,tenantId}"));
    assertThat(searchResultLinks.getPrevious(), notNullValue());
    assertThat(searchResultLinks.getPrevious().getMethod(), is(MethodEnum.GET));
    assertThat(searchResultLinks.getPrevious().getHref(),
        is("/agencyadmin/agencies?page=1&perPage=20&q=keyword{&excludeDeleted,tenantId}"));
    assertThat(searchResultLinks.getNext(), notNullValue());
    assertThat(searchResultLinks.getNext().getMethod(), is(MethodEnum.GET));
    assertThat(searchResultLinks.getNext().getHref(),
        is("/agencyadmin/agencies?page=3&perPage=20&q=keyword{&excludeDeleted,tenantId}"));
    assertThat(searchResultLinks.getSearch(), notNullValue());
    assertThat(searchResultLinks.getSearch().getMethod(), is(MethodEnum.GET));
    assertThat(searchResultLinks.getSearch().getHref(),
        is("/agencyadmin/agencies?page=2&perPage=20{&q,excludeDeleted,tenantId}"));
  }

  @Test
  void buildAgencyAdminSearchResult_Should_havePreviousLink_When_currentPageIsNotTheFirst() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withKeyword("keyword")
        .withPage(2)
        .withPerPage(20)
        .withTotalResults(50)
        .buildSearchResultLinks();

    assertThat(searchResultLinks.getPrevious(), notNullValue());
    assertThat(searchResultLinks.getPrevious().getHref(),
        endsWith("/agencyadmin/agencies?page=1&perPage=20&q=keyword{&excludeDeleted,tenantId}"));
  }

  @Test
  void buildAgencyAdminSearchResult_ShouldNot_havePreviousLink_When_currentPageIsTheFirst() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withKeyword("keyword")
        .withPage(1)
        .withPerPage(20)
        .withTotalResults(50)
        .buildSearchResultLinks();

    assertThat(searchResultLinks.getPrevious(), nullValue());
  }

  @Test
  void buildAgencyAdminSearchResult_Should_haveNextLink_When_currentPageIsNotTheLast() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withKeyword("keyword")
        .withPage(2)
        .withPerPage(20)
        .withTotalResults(50)
        .buildSearchResultLinks();

    assertThat(searchResultLinks.getNext(), notNullValue());
    assertThat(searchResultLinks.getNext().getHref(),
        endsWith("/agencyadmin/agencies?page=3&perPage=20&q=keyword{&excludeDeleted,tenantId}"));
  }

  @Test
  void buildAgencyAdminSearchResult_ShouldNot_haveNextLink_When_currentPageIsTheLast() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withKeyword("keyword")
        .withPage(3)
        .withPerPage(20)
        .withTotalResults(50)
        .buildSearchResultLinks();

    assertThat(searchResultLinks.getNext(), nullValue());
  }

  @Test
  void buildSearchResultLinks_Should_returnPlaceHolderSelfLink_When_keywordIsNotSet() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withPage(1)
        .withPerPage(20)
        .buildSearchResultLinks();

    assertThat(searchResultLinks, notNullValue());
    assertThat(searchResultLinks.getSelf().getHref(),
        is("/agencyadmin/agencies?page=1&perPage=20{&q,excludeDeleted,tenantId}"));
  }

  @Test
  void buildSearchResultLinks_Should_returnDefaultPaginationValues_When_noParametersAreSet() {
    var searchResultLinks = SearchResultLinkBuilder.getInstance()
        .buildSearchResultLinks();

    assertThat(searchResultLinks, notNullValue());
    assertThat(searchResultLinks.getSelf().getHref(),
        is("/agencyadmin/agencies?page=1&perPage=20{&q,excludeDeleted,tenantId}"));
  }

}
