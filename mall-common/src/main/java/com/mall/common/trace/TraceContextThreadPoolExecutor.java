package com.mall.common.trace;

import org.apache.skywalking.apm.toolkit.trace.CallableWrapper;
import org.apache.skywalking.apm.toolkit.trace.RunnableWrapper;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 包装提交到池子的任务，把 SkyWalking Trace 上下文带进工作线程。
 * <p>
 * 干什么：秒杀等自定义 {@link ThreadPoolExecutor} 上，让子线程日志仍能打出 [%tid]。
 * 无 Agent 时 Wrapper 为空操作，不影响业务。
 */
public class TraceContextThreadPoolExecutor extends ThreadPoolExecutor {

    public TraceContextThreadPoolExecutor(int corePoolSize,
                                          int maximumPoolSize,
                                          long keepAliveTime,
                                          TimeUnit unit,
                                          BlockingQueue<Runnable> workQueue,
                                          ThreadFactory threadFactory,
                                          RejectedExecutionHandler handler) {
        super(corePoolSize, maximumPoolSize, keepAliveTime, unit, workQueue, threadFactory, handler);
    }

    @Override
    public void execute(Runnable command) {
        super.execute(RunnableWrapper.of(command));
    }

    @Override
    public Future<?> submit(Runnable task) {
        return super.submit(RunnableWrapper.of(task));
    }

    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        return super.submit(RunnableWrapper.of(task), result);
    }

    @Override
    public <T> Future<T> submit(Callable<T> task) {
        return super.submit(CallableWrapper.of(task));
    }
}
