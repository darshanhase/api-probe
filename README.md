# API Probe

## Overview

API Probe is a Spring Boot based REST API testing and monitoring tool designed to simplify API validation, troubleshooting, and response analysis.

The application allows users to send HTTP requests, inspect responses, monitor latency, and store request history for future analysis.

## Problem Statement

Developers and testers often need a lightweight solution to validate APIs, inspect response payloads, verify status codes, and troubleshoot endpoint behavior.

API Probe was developed to provide a centralized platform for testing REST APIs and maintaining request-response history.

## Features

* Supports GET, POST, PUT and DELETE requests
* Custom request headers
* JSON payload support
* HTTP response analysis
* Status code monitoring
* Response latency measurement
* Request and response history tracking
* Centralized exception handling
* Layered Spring Boot architecture

## Tech Stack

* Java
* Spring Boot
* Spring Data JPA
* Hibernate
* MySQL / PostgreSQL
* Maven
* Git

## Architecture

Client Request
↓
Controller Layer
↓
Service Layer
↓
Repository Layer
↓
Database

## Request Flow

1. User submits API request.
2. Controller receives request.
3. Service validates request details.
4. HTTP client executes API call.
5. Response is processed.
6. Status code and latency are captured.
7. Request and response metadata are stored.
8. Results are returned to user.

## Database Design

RequestHistory

* id
* endpoint
* requestType
* statusCode
* responseTime
* timestamp

## Learning Outcomes

* REST API fundamentals
* Spring Boot architecture
* Exception handling
* Database integration using JPA
* HTTP protocol understanding
* Backend application design

## Future Improvements

* Authentication and authorization
* API collections
* Scheduled health checks
* Dashboard analytics
* Export reports functionality
* Swagger/OpenAPI integration
