package com.vendora.ordering.model;

// Also the bill type: a queue order has its own bill, a table collects many orders on one.
public enum OrderChannel {
    QUEUE,
    TABLE
}
