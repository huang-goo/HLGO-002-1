package com.apptasticsoftware.rssreader;

import com.apptasticsoftware.rssreader.internal.stream.AutoCloseStream;
import com.apptasticsoftware.rssreader.util.ItemComparator;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class FeedAggregator {

    private static final Comparator<Item> DEFAULT_COMPARATOR = ItemComparator.newestPublishedItemFirst();

    private final AbstractRssReader<? extends Channel, ? extends Item> reader;
    private Comparator<Item> comparator = DEFAULT_COMPARATOR;

    public FeedAggregator(AbstractRssReader<? extends Channel, ? extends Item> reader) {
        Objects.requireNonNull(reader, "RSS reader must not be null");
        this.reader = reader;
    }

    public FeedAggregator setComparator(Comparator<Item> comparator) {
        Objects.requireNonNull(comparator, "Comparator must not be null");
        this.comparator = comparator;
        return this;
    }

    public Stream<Item> aggregate(Collection<String> urls) {
        Objects.requireNonNull(urls, "URLs collection must not be null");
        urls.forEach(url -> Objects.requireNonNull(url, "URL must not be null. Url: " + url));

        if (urls.isEmpty()) {
            return Stream.empty();
        }

        var sortedItems = reader.read(urls)
                .sorted(comparator)
                .collect(Collectors.toList());

        var seen = new LinkedHashSet<String>();
        return AutoCloseStream.of(sortedItems.stream()
                .filter(item -> {
                    var key = item.getGuid()
                            .or(item::getTitle)
                            .orElse(null);
                    if (key == null) {
                        return true;
                    }
                    return seen.add(key);
                }));
    }
}
