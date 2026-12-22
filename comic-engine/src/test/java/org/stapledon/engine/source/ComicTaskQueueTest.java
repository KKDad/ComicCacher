package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.stapledon.engine.management.ComicRecordService;

class ComicTaskQueueTest {

    private final List<Runnable> waiting = new ArrayList<>();
    private final List<String> done = new ArrayList<>();
    private final ComicRecordService comics = mock(ComicRecordService.class);

    @Test
    void workIsQueuedOncePerComicUntilItHasRun() {
        ComicTaskQueue queue = new ComicTaskQueue(waiting::add, comics);

        assertThat(queue.submit(1, () -> done.add("first"))).isTrue();
        assertThat(queue.submit(1, () -> done.add("second"))).isTrue();
        assertThat(queue.submit(2, () -> done.add("other"))).isTrue();
        assertThat(queue.isPending(1)).isTrue();
        waiting.forEach(Runnable::run);

        assertThat(done).containsExactly("first", "other");
        assertThat(queue.isPending(1)).isFalse();
    }

    @Test
    void failedWorkIsNoLongerPending() {
        ComicTaskQueue queue = new ComicTaskQueue(Runnable::run, comics);

        assertThat(queue.submit(1, () -> {
            throw new IllegalStateException("broken");
        })).isTrue();

        assertThat(queue.isPending(1)).isFalse();
    }

    @Test
    void workIsDroppedWhenTheExecutorIsFull() {
        Executor full = _ -> {
            throw new TaskRejectedException("full");
        };
        ComicTaskQueue queue = new ComicTaskQueue(full, comics);

        assertThat(queue.submit(1, () -> done.add("dropped"))).isFalse();

        assertThat(queue.isPending(1)).isFalse();
        assertThat(done).isEmpty();
    }
}
