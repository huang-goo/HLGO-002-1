package com.apptasticsoftware.rssreader;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FeedAggregatorTest {

    @Test
    void aggregateMultipleFeeds() throws IOException {
        var feed1 = rssFeed("Feed1", "Item A", "guid-a", "Wed, 01 Jun 2022 10:00:00 +0200");
        var feed2 = rssFeed("Feed2", "Item B", "guid-b", "Thu, 02 Jun 2022 14:00:00 +0200");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(2);
        assertThat(items.get(0).getTitle()).hasValue("Item B");
        assertThat(items.get(1).getTitle()).hasValue("Item A");
    }

    @Test
    void aggregateSortsByPubDateDescending() throws IOException {
        var feed1 = rssFeed("Feed1", "Old item", "guid-old", "Mon, 01 Jan 2024 08:00:00 +0000");
        var feed2 = rssFeed("Feed2", "New item", "guid-new", "Fri, 01 Mar 2024 12:00:00 +0000");
        var feed3 = rssFeed("Feed3", "Mid item", "guid-mid", "Wed, 01 Feb 2024 10:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);
        mockUrl(reader, "https://feed3.com", feed3);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com", "https://feed3.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(3);
        assertThat(items.get(0).getTitle()).hasValue("New item");
        assertThat(items.get(1).getTitle()).hasValue("Mid item");
        assertThat(items.get(2).getTitle()).hasValue("Old item");
    }

    @Test
    void deduplicatesByGuid() throws IOException {
        var feed1 = rssFeed("Feed1", "Item A", "shared-guid", "Wed, 01 Jun 2022 10:00:00 +0200");
        var feed2 = rssFeed("Feed2", "Item A duplicate", "shared-guid", "Wed, 01 Jun 2022 10:00:00 +0200");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getGuid()).hasValue("shared-guid");
    }

    @Test
    void deduplicatesByTitleWhenGuidIsAbsent() throws IOException {
        var feed1 = rssFeedWithoutGuid("Feed1", "Same title", "Mon, 01 Jan 2024 08:00:00 +0000");
        var feed2 = rssFeedWithoutGuid("Feed2", "Same title", "Mon, 01 Jan 2024 10:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getTitle()).hasValue("Same title");
    }

    @Test
    void keepsItemWithNewestDateWhenDuplicate() throws IOException {
        var feed1 = rssFeed("Feed1", "Item A", "shared-guid", "Mon, 01 Jan 2024 08:00:00 +0000");
        var feed2 = rssFeed("Feed2", "Item A newer", "shared-guid", "Fri, 01 Mar 2024 12:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getTitle()).hasValue("Item A newer");
    }

    @Test
    void differentGuidsAndTitlesAreKept() throws IOException {
        var feed1 = rssFeed("Feed1", "Item A", "guid-a", "Mon, 01 Jan 2024 08:00:00 +0000");
        var feed2 = rssFeed("Feed2", "Item B", "guid-b", "Mon, 01 Jan 2024 10:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(2);
    }

    @Test
    void itemsWithoutGuidOrTitleAreKept() throws IOException {
        var feed = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<rss version=\"2.0\">\n" +
                "<channel>\n" +
                "<title>Feed</title>\n" +
                "<description>Desc</description>\n" +
                "<link>https://www.example.com/</link>\n" +
                "<item>\n" +
                "<description>No title or guid</description>\n" +
                "<pubDate>Mon, 01 Jan 2024 08:00:00 +0000</pubDate>\n" +
                "<link>https://www.example.com/item1</link>\n" +
                "</item>\n" +
                "</channel>\n" +
                "</rss>\n";

        var reader = spyRssReader();
        mockUrl(reader, "https://feed.com", feed);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getTitle()).isEmpty();
        assertThat(items.get(0).getGuid()).isEmpty();
    }

    @Test
    void emptyUrlsReturnsEmptyStream() {
        var reader = new RssReader();
        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(Collections.emptyList())
                .collect(Collectors.toList());

        assertThat(items).isEmpty();
    }

    @Test
    void singleFeedAggregation() throws IOException {
        var feed = rssFeed("Feed1", "Item A", "guid-a", "Mon, 01 Jan 2024 08:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getTitle()).hasValue("Item A");
    }

    @Test
    void customComparatorIsApplied() throws IOException {
        var feed1 = rssFeed("Feed1", "Old item", "guid-old", "Mon, 01 Jan 2024 08:00:00 +0000");
        var feed2 = rssFeed("Feed2", "New item", "guid-new", "Fri, 01 Mar 2024 12:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader)
                .setComparator(com.apptasticsoftware.rssreader.util.ItemComparator.oldestPublishedItemFirst());
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(2);
        assertThat(items.get(0).getTitle()).hasValue("Old item");
        assertThat(items.get(1).getTitle()).hasValue("New item");
    }

    @Test
    void guidTakesPrecedenceOverTitleForDedup() throws IOException {
        var feed1 = rssFeed("Feed1", "Title X", "guid-unique-1", "Mon, 01 Jan 2024 08:00:00 +0000");
        var feed2 = rssFeed("Feed2", "Title X", "guid-unique-2", "Mon, 01 Jan 2024 10:00:00 +0000");

        var reader = spyRssReader();
        mockUrl(reader, "https://feed1.com", feed1);
        mockUrl(reader, "https://feed2.com", feed2);

        var aggregator = new FeedAggregator(reader);
        var items = aggregator.aggregate(List.of("https://feed1.com", "https://feed2.com"))
                .collect(Collectors.toList());

        assertThat(items).hasSize(2);
    }

    @Test
    void nullReaderThrowsException() {
        assertThrows(NullPointerException.class, () -> new FeedAggregator(null));
    }

    @Test
    void nullUrlsThrowsException() {
        var aggregator = new FeedAggregator(new RssReader());
        assertThrows(NullPointerException.class, () -> aggregator.aggregate(null));
    }

    @Test
    void nullUrlInCollectionThrowsException() {
        var aggregator = new FeedAggregator(new RssReader());
        assertThrows(NullPointerException.class, () -> aggregator.aggregate(Arrays.asList("https://feed.com", null)));
    }

    private String rssFeed(String channelTitle, String itemTitle, String guid, String pubDate) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<rss version=\"2.0\">\n" +
                "<channel>\n" +
                "<title>" + channelTitle + "</title>\n" +
                "<description>Description</description>\n" +
                "<link>https://www.example.com/</link>\n" +
                "<item>\n" +
                "<guid isPermaLink=\"false\">" + guid + "</guid>\n" +
                "<title>" + itemTitle + "</title>\n" +
                "<description>Description for " + itemTitle + "</description>\n" +
                "<pubDate>" + pubDate + "</pubDate>\n" +
                "<link>https://www.example.com/" + guid + "</link>\n" +
                "</item>\n" +
                "</channel>\n" +
                "</rss>\n";
    }

    private String rssFeedWithoutGuid(String channelTitle, String itemTitle, String pubDate) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<rss version=\"2.0\">\n" +
                "<channel>\n" +
                "<title>" + channelTitle + "</title>\n" +
                "<description>Description</description>\n" +
                "<link>https://www.example.com/</link>\n" +
                "<item>\n" +
                "<title>" + itemTitle + "</title>\n" +
                "<description>Description for " + itemTitle + "</description>\n" +
                "<pubDate>" + pubDate + "</pubDate>\n" +
                "<link>https://www.example.com/" + itemTitle.replace(' ', '-') + "</link>\n" +
                "</item>\n" +
                "</channel>\n" +
                "</rss>\n";
    }

    @SuppressWarnings("unchecked")
    private RssReader spyRssReader() {
        return Mockito.spy(RssReader.class);
    }

    @SuppressWarnings("unchecked")
    private void mockUrl(RssReader reader, String url, String responseXml) {
        var httpResponse = mock(HttpResponse.class);
        doReturn(URI.create(url)).when(httpResponse).uri();
        InputStream responseStream = new ByteArrayInputStream(responseXml.getBytes());
        doReturn(responseStream).when(httpResponse).body();

        HttpHeaders httpHeaders = HttpHeaders.of(new HashMap<>(), (a, b) -> true);
        doReturn(httpHeaders).when(httpResponse).headers();

        var future = CompletableFuture.completedFuture(httpResponse);
        doReturn(future).when(reader).sendAsyncRequest(url);
    }
}
