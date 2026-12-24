package com.watermelon.music.data.queue;

import java.util.ArrayList;
import java.util.List;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.stream.StreamExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

/** In Java, because NewPipe's list class is written in a newer Kotlin than this project can read. */
final class RelatedVideos {
    private RelatedVideos() {}

    static List<StreamInfoItem> of(StreamExtractor page) throws Exception {
        List<StreamInfoItem> out = new ArrayList<>();
        var related = page.getRelatedItems();
        if (related != null) for (InfoItem item : related.getItems()) if (item instanceof StreamInfoItem s) out.add(s);
        return out;
    }
}
