# Java 后端开发技术栈组件目录（通用清单）

> **来源**：用户提供的《Java 后端开发技术栈 Rules 文档》，收录于 **2026-11-28**。原文实质内容未改，仅加本段说明。
> **性质**：通用生态查表资料，**不是本项目的现状，也不是引入授权**。本项目现状以 `servers/pom.xml`（Java 17 / Spring Boot 3.2.5 / MySQL + Redis + Kafka）为准；新增依赖必须先走 `selection-workflow.md` 的兼容闸门并报告人工决策。
> **版本与体积**：下列版本号、jar / 镜像大小均为原文档标注的近似值，未经 Maven Central 或官方 release notes 逐一验证，引用时标「待核实」；安装命令未在本机逐一执行。

## 版本与约定

- **必要性分级**：P0（缺了项目无法交付或上线必出事故）、P1（重要但可后期补）、P2（特定场景才需要）。
- **大小标注**：jar 包体积指 Maven Central 下载的压缩包大小；独立软件指安装包或 Docker 镜像大小（近似值）。
- **安装方式**：优先提供 Maven/Gradle 坐标；对于服务器组件同时提供 Docker 运行命令和系统包管理器示例。

---

## 一、Web 与 API 层

### 1. Spring Boot Starter Web

- **必要性**：P0
- **典型大小**：~2.5 MB（含嵌入式 Tomcat）
- **安装方式**：

```xml
<!-- Maven -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>
```

```groovy
// Gradle
implementation 'org.springframework.boot:spring-boot-starter-web'
```

### 2. Undertow（替代 Tomcat）

- **必要性**：P2
- **典型大小**：~3 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-undertow</artifactId>
</dependency>
```

排除 Tomcat 后引入 Undertow starter 即可。

### 3. Reactor Netty（WebFlux 核心）

- **必要性**：P2
- **典型大小**：~2 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-webflux</artifactId>
</dependency>
```

### 4. SpringDoc OpenAPI UI

- **必要性**：P1
- **典型大小**：~1.2 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>2.6.0</version>
</dependency>
```

```groovy
implementation 'org.springdoc:springdoc-openapi-starter-webmvc-ui:2.6.0'
```

### 5. gRPC（grpc-netty-shaded）

- **必要性**：P2
- **典型大小**：~6 MB（不含 protobuf）
- **安装方式**：

```xml
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-netty-shaded</artifactId>
    <version>1.62.0</version>
</dependency>
<dependency>
    <groupId>io.grpc</groupId>
    <artifactId>grpc-protobuf</artifactId>
    <version>1.62.0</version>
</dependency>
```

### 6. Apache CXF（JAX-WS）

- **必要性**：P2
- **典型大小**：~8 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.apache.cxf</groupId>
    <artifactId>cxf-rt-frontend-jaxws</artifactId>
    <version>4.0.3</version>
</dependency>
```

---

## 二、数据访问与 ORM

### 1. MyBatis Spring Boot Starter

- **必要性**：P1
- **典型大小**：~700 KB
- **安装方式**：

```xml
<dependency>
    <groupId>org.mybatis.spring.boot</groupId>
    <artifactId>mybatis-spring-boot-starter</artifactId>
    <version>3.0.3</version>
</dependency>
```

```groovy
implementation 'org.mybatis.spring.boot:mybatis-spring-boot-starter:3.0.3'
```

### 2. MyBatis Plus

- **必要性**：P2
- **典型大小**：~1.5 MB
- **安装方式**：

```xml
<dependency>
    <groupId>com.baomidou</groupId>
    <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
    <version>3.5.7</version>
</dependency>
```

### 3. Spring Data JPA + Hibernate

- **必要性**：P1
- **典型大小**：~6 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-jpa</artifactId>
</dependency>
```

### 4. Spring Data MongoDB

- **必要性**：P2
- **典型大小**：~1.8 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-mongodb</artifactId>
</dependency>
```

### 5. ShardingSphere JDBC

- **必要性**：P2
- **典型大小**：~10 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.apache.shardingsphere</groupId>
    <artifactId>shardingsphere-jdbc-core-spring-boot-starter</artifactId>
    <version>5.5.0</version>
</dependency>
```

### 6. Druid 连接池

- **必要性**：P1
- **典型大小**：~1.5 MB
- **安装方式**：

```xml
<dependency>
    <groupId>com.alibaba</groupId>
    <artifactId>druid-spring-boot-starter</artifactId>
    <version>1.2.23</version>
</dependency>
```

### 7. HikariCP

- **必要性**：P0（Spring Boot 默认内置）
- **典型大小**：~300 KB
- **安装方式**：无需单独引入，`spring-boot-starter-jdbc` 或 `spring-boot-starter-data-jpa` 已自动包含。

---

## 三、缓存与 NoSQL

### 1. Redis（服务器）

- **必要性**：P1
- **典型大小**：~7 MB（Linux 二进制），Docker 镜像约 30 MB
- **安装方式**：

```bash
# Docker
docker run -d --name redis -p 6379:6379 redis:7-alpine

# Ubuntu
sudo apt install redis-server
```

### 2. Redisson

- **必要性**：P2
- **典型大小**：~3 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.redisson</groupId>
    <artifactId>redisson-spring-boot-starter</artifactId>
    <version>3.35.0</version>
</dependency>
```

### 3. Ehcache

- **必要性**：P2
- **典型大小**：~1.2 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.ehcache</groupId>
    <artifactId>ehcache</artifactId>
    <version>3.10.8</version>
</dependency>
```

### 4. Caffeine

- **必要性**：P1
- **典型大小**：~600 KB
- **安装方式**：

```xml
<dependency>
    <groupId>com.github.ben-manes.caffeine</groupId>
    <artifactId>caffeine</artifactId>
    <version>3.1.8</version>
</dependency>
```

### 5. Elasticsearch（服务器）

- **必要性**：P2
- **典型大小**：~350 MB（tgz），Docker 镜像约 1.1 GB
- **安装方式**：

```bash
# Docker
docker run -d --name es -p 9200:9200 -e "discovery.type=single-node" elasticsearch:8.13.0

# 官网下载 tgz 解压运行
wget https://artifacts.elastic.co/downloads/elasticsearch/elasticsearch-8.13.0-linux-x86_64.tar.gz
tar -xzf elasticsearch-8.13.0-linux-x86_64.tar.gz
cd elasticsearch-8.13.0 && ./bin/elasticsearch
```

### 6. MongoDB（服务器）

- **必要性**：P2
- **典型大小**：~200 MB（tgz），Docker 镜像约 700 MB
- **安装方式**：

```bash
# Docker
docker run -d --name mongo -p 27017:27017 mongo:7

# Ubuntu
sudo apt install mongodb-server-core
```

---

## 四、消息与事件

### 1. Kafka（服务器）

- **必要性**：P1
- **典型大小**：~70 MB（tgz），Docker 镜像约 400 MB
- **安装方式**：

```bash
# Docker（含 Zookeeper）
docker compose up -d  # 使用 confluentinc/cp-kafka 镜像

# 官网下载二进制
wget https://downloads.apache.org/kafka/3.7.0/kafka_2.13-3.7.0.tgz
tar -xzf kafka_2.13-3.7.0.tgz
cd kafka_2.13-3.7.0 && bin/zookeeper-server-start.sh config/zookeeper.properties &
bin/kafka-server-start.sh config/server.properties
```

### 2. RabbitMQ（服务器）

- **必要性**：P1
- **典型大小**：~50 MB（安装包），Erlang 运行时另算，Docker 镜像约 200 MB
- **安装方式**：

```bash
# Docker
docker run -d --name rabbitmq -p 5672:5672 -p 15672:15672 rabbitmq:3-management

# Ubuntu
sudo apt install rabbitmq-server
```

### 3. Spring Cloud Stream

- **必要性**：P2
- **典型大小**：~2 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-stream</artifactId>
</dependency>
```

需配合 Binder（如 `spring-cloud-stream-binder-kafka`）。

### 4. EventBus / Guava

- **必要性**：P2
- **典型大小**：~300 KB
- **安装方式**：

```xml
<dependency>
    <groupId>com.google.guava</groupId>
    <artifactId>guava</artifactId>
    <version>33.2.0-jre</version>
</dependency>
```

### 5. RocketMQ（服务器）

- **必要性**：P2
- **典型大小**：~80 MB（tgz）
- **安装方式**：

```bash
# Docker
docker run -d --name rmqnamesrv -p 9876:9876 apache/rocketmq:5.2.0 sh mqnamesrv
docker run -d --name rmqbroker --link rmqnamesrv -p 10911:10911 apache/rocketmq:5.2.0 sh mqbroker -c /home/rocketmq/rocketmq-5.2.0/conf/broker.conf -n rmqnamesrv:9876
```

---

## 五、配置与服务治理

### 1. Nacos（服务器）

- **必要性**：P2
- **典型大小**：~90 MB（tar.gz）
- **安装方式**：

```bash
# Docker
docker run -d --name nacos -p 8848:8848 -e MODE=standalone nacos/nacos-server:v2.3.2

# 官网下载解压运行
wget https://github.com/alibaba/nacos/releases/download/2.3.2/nacos-server-2.3.2.tar.gz
tar -xzf nacos-server-2.3.2.tar.gz
cd nacos/bin && sh startup.sh -m standalone
```

### 2. Apollo（服务器）

- **必要性**：P2
- **典型大小**：~120 MB（zip）
- **安装方式**：

```bash
# Docker（Quick Start）
docker pull apolloconfig/apollo-quick-start
docker run -d --name apollo -p 8070:8070 apolloconfig/apollo-quick-start
```

### 3. Consul（服务器）

- **必要性**：P2
- **典型大小**：~60 MB（二进制）
- **安装方式**：

```bash
# Docker
docker run -d --name consul -p 8500:8500 consul:1.18

# Ubuntu
sudo apt install consul
```

### 4. Sentinel（客户端 jar）

- **必要性**：P2
- **典型大小**：~800 KB
- **安装方式**：

```xml
<dependency>
    <groupId>com.alibaba.csp</groupId>
    <artifactId>sentinel-core</artifactId>
    <version>1.8.7</version>
</dependency>
```

### 5. Resilience4j

- **必要性**：P1
- **典型大小**：~500 KB
- **安装方式**：

```xml
<dependency>
    <groupId>io.github.resilience4j</groupId>
    <artifactId>resilience4j-spring-boot3</artifactId>
    <version>2.2.0</version>
</dependency>
```

---

## 六、监控与可观测性

### 1. Micrometer Registry Prometheus

- **必要性**：P0
- **典型大小**：~150 KB
- **安装方式**：

```xml
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-registry-prometheus</artifactId>
</dependency>
```

配合 `spring-boot-starter-actuator` 使用。

### 2. Grafana（服务器）

- **必要性**：P1
- **典型大小**：~80 MB（deb），Docker 镜像约 250 MB
- **安装方式**：

```bash
# Docker
docker run -d --name grafana -p 3000:3000 grafana/grafana:latest

# Ubuntu
sudo apt install grafana
```

### 3. Prometheus（服务器）

- **必要性**：P1
- **典型大小**：~60 MB（二进制），Docker 镜像约 180 MB
- **安装方式**：

```bash
# Docker
docker run -d --name prometheus -p 9090:9090 prom/prometheus:latest

# 官网下载
wget https://github.com/prometheus/prometheus/releases/download/v2.53.0/prometheus-2.53.0.linux-amd64.tar.gz
tar -xzf prometheus-2.53.0.linux-amd64.tar.gz
cd prometheus-2.53.0.linux-amd64 && ./prometheus
```

### 4. SkyWalking Agent

- **必要性**：P2
- **典型大小**：~30 MB（agent 包）
- **安装方式**：

```bash
# 下载 agent
wget https://dlcdn.apache.org/skywalking/java-agent/9.2.0/apache-skywalking-java-agent-9.2.0.tgz
tar -xzf apache-skywalking-java-agent-9.2.0.tgz
# 启动时添加 JVM 参数
java -javaagent:/path/to/skywalking-agent.jar -Dskywalking.agent.service_name=my-service -jar my-app.jar
```

### 5. Zipkin（服务器）

- **必要性**：P2
- **典型大小**：~50 MB（jar）
- **安装方式**：

```bash
# Docker
docker run -d --name zipkin -p 9411:9411 openzipkin/zipkin:latest

# 直接运行 jar
wget https://repo1.maven.org/maven2/io/zipkin/zipkin-server/3.4.2/zipkin-server-3.4.2-exec.jar
java -jar zipkin-server-3.4.2-exec.jar
```

### 6. ELK（Logstash + ES + Kibana）

- **必要性**：P1
- **典型大小**：ES ~350 MB，Logstash ~280 MB，Kibana ~300 MB
- **安装方式**（Docker Compose 推荐）：

```yaml
version: '3'
services:
  elasticsearch:
    image: elasticsearch:8.13.0
    environment:
      - discovery.type=single-node
  logstash:
    image: logstash:8.13.0
    volumes:
      - ./logstash.conf:/usr/share/logstash/pipeline/logstash.conf
  kibana:
    image: kibana:8.13.0
    ports:
      - "5601:5601"
```

### 7. Loki + Promtail（轻量日志）

- **必要性**：P1
- **典型大小**：~40 MB（二进制）
- **安装方式**：

```bash
# Docker
docker run -d --name loki -p 3100:3100 grafana/loki:latest
docker run -d --name promtail -v /var/log:/var/log grafana/promtail:latest -config.file=/etc/promtail/config.yml
```

---

## 七、数据库迁移与版本控制

### 1. Flyway Core + MySQL

- **必要性**：P0
- **典型大小**：~1.5 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-core</artifactId>
</dependency>
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-mysql</artifactId>
</dependency>
```

```groovy
implementation 'org.flywaydb:flyway-core'
implementation 'org.flywaydb:flyway-mysql'
```

### 2. Liquibase Core

- **必要性**：P1
- **典型大小**：~3 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.liquibase</groupId>
    <artifactId>liquibase-core</artifactId>
</dependency>
```

### 3. Git（客户端）

- **必要性**：P0
- **典型大小**：~50 MB（安装包）
- **安装方式**：

```bash
# Ubuntu
sudo apt install git

# macOS
brew install git
```

---

## 八、容器与部署

### 1. Docker Engine

- **必要性**：P1
- **典型大小**：~150 MB（deb 包）
- **安装方式**：

```bash
# Ubuntu（官方脚本）
curl -fsSL https://get.docker.com -o get-docker.sh
sudo sh get-docker.sh

# macOS
brew install --cask docker
```

### 2. Docker Compose

- **必要性**：P1
- **典型大小**：~25 MB（二进制）
- **安装方式**：

```bash
# Linux（下载二进制）
sudo curl -L "https://github.com/docker/compose/releases/download/v2.27.0/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
sudo chmod +x /usr/local/bin/docker-compose

# macOS（Docker Desktop 已内置）
```

### 3. Kubernetes（minikube）

- **必要性**：P2
- **典型大小**：~200 MB（二进制）
- **安装方式**：

```bash
# Linux
curl -LO https://storage.googleapis.com/minikube/releases/latest/minikube-linux-amd64
sudo install minikube-linux-amd64 /usr/local/bin/minikube

# macOS
brew install minikube
```

### 4. Helm

- **必要性**：P2
- **典型大小**：~40 MB（二进制）
- **安装方式**：

```bash
# 官方脚本
curl https://raw.githubusercontent.com/helm/helm/main/scripts/get-helm-3 | bash

# macOS
brew install helm
```

### 5. Jenkins（war）

- **必要性**：P1
- **典型大小**：~80 MB
- **安装方式**：

```bash
# Docker
docker run -d --name jenkins -p 8080:8080 -p 50000:50000 jenkins/jenkins:lts

# 直接运行 war
wget https://get.jenkins.io/war-stable/2.440.3/jenkins.war
java -jar jenkins.war
```

---

## 九、测试与质量

### 1. Testcontainers

- **必要性**：P1
- **典型大小**：~4 MB（核心库）
- **安装方式**：

```xml
<dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>testcontainers</artifactId>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>mysql</artifactId>
    <scope>test</scope>
</dependency>
```

### 2. Mockito Inline

- **必要性**：P0
- **典型大小**：~500 KB
- **安装方式**：

```xml
<dependency>
    <groupId>org.mockito</groupId>
    <artifactId>mockito-inline</artifactId>
    <version>5.12.0</version>
    <scope>test</scope>
</dependency>
```

注：Spring Boot 3.2+ 默认使用 Mockito 5.x，`mockito-inline` 已合并至核心包，通常无需单独引入。

### 3. AssertJ

- **必要性**：P1
- **典型大小**：~1 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.assertj</groupId>
    <artifactId>assertj-core</artifactId>
    <version>3.26.0</version>
    <scope>test</scope>
</dependency>
```

### 4. Jacoco

- **必要性**：P1
- **典型大小**：~1.5 MB（agent）
- **安装方式**（Maven Plugin）：

```xml
<plugin>
    <groupId>org.jacoco</groupId>
    <artifactId>jacoco-maven-plugin</artifactId>
    <version>0.8.12</version>
    <executions>
        <execution><goals><goal>prepare-agent</goal></goals></execution>
        <execution><id>report</id><phase>verify</phase><goals><goal>report</goal></goals></execution>
    </executions>
</plugin>
```

### 5. SonarQube Scanner

- **必要性**：P2
- **典型大小**：~5 MB（CLI）
- **安装方式**：

```bash
# Docker
docker run -d --name sonarqube -p 9000:9000 sonarqube:community

# 本地 CLI（配合 Maven）
mvn sonar:sonar -Dsonar.host.url=http://localhost:9000
```

### 6. Checkstyle / PMD

- **必要性**：P2
- **典型大小**：~2 MB
- **安装方式**（Maven Plugin）：

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-checkstyle-plugin</artifactId>
    <version>3.4.0</version>
</plugin>
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-pmd-plugin</artifactId>
    <version>3.22.0</version>
</plugin>
```

---

## 十、其他实用工具

### 1. Lombok

- **必要性**：P1
- **典型大小**：~1.8 MB（jar）
- **安装方式**：

```xml
<dependency>
    <groupId>org.projectlombok</groupId>
    <artifactId>lombok</artifactId>
    <optional>true</optional>
</dependency>
```

需 IDE 插件支持。

### 2. MapStruct

- **必要性**：P1
- **典型大小**：~300 KB
- **安装方式**：

```xml
<dependency>
    <groupId>org.mapstruct</groupId>
    <artifactId>mapstruct</artifactId>
    <version>1.6.0.Beta2</version>
</dependency>
<dependency>
    <groupId>org.mapstruct</groupId>
    <artifactId>mapstruct-processor</artifactId>
    <version>1.6.0.Beta2</version>
    <scope>provided</scope>
</dependency>
```

### 3. EasyExcel

- **必要性**：P2
- **典型大小**：~2 MB
- **安装方式**：

```xml
<dependency>
    <groupId>com.alibaba</groupId>
    <artifactId>easyexcel</artifactId>
    <version>3.3.4</version>
</dependency>
```

### 4. iText / Apache PDFBox

- **必要性**：P2
- **典型大小**：~5 MB
- **安装方式**：

```xml
<!-- iText 7 Community -->
<dependency>
    <groupId>com.itextpdf</groupId>
    <artifactId>itext7-core</artifactId>
    <version>7.2.6</version>
    <type>pom</type>
</dependency>
<!-- PDFBox -->
<dependency>
    <groupId>org.apache.pdfbox</groupId>
    <artifactId>pdfbox</artifactId>
    <version>3.0.1</version>
</dependency>
```

### 5. Quartz Scheduler

- **必要性**：P2
- **典型大小**：~2 MB
- **安装方式**：

```xml
<dependency>
    <groupId>org.quartz-scheduler</groupId>
    <artifactId>quartz</artifactId>
    <version>2.3.2</version>
</dependency>
```

### 6. XXL-Job（server + client）

- **必要性**：P2
- **典型大小**：~10 MB（jar）
- **安装方式**：

```bash
# 调度中心 Docker
docker run -d --name xxl-job-admin -p 8080:8080 xuxueli/xxl-job-admin:2.4.1

# 客户端依赖
<dependency>
    <groupId>com.xuxueli</groupId>
    <artifactId>xxl-job-core</artifactId>
    <version>2.4.1</version>
</dependency>
```

---

## 附录：技术选型检查清单

### MVP / 原型阶段（P0 必须）

- [ ] Spring Boot Starter Web
- [ ] 数据库驱动（MySQL/PostgreSQL）
- [ ] HikariCP（默认）
- [ ] JUnit 5 + Mockito
- [ ] Maven/Gradle
- [ ] SLF4J + Logback
- [ ] Actuator + Micrometer Prometheus
- [ ] Git

### 正式上线前（P1 应补）

- [ ] Flyway 或 Liquibase
- [ ] Redis + Spring Data Redis
- [ ] Kafka 或 RabbitMQ
- [ ] SpringDoc OpenAPI
- [ ] Docker + Docker Compose
- [ ] 结构化日志（Logstash/Loki）
- [ ] Resilience4j 或 Sentinel
- [ ] Testcontainers（集成测试）
- [ ] Jacoco（覆盖率）

### 规模化运营（P2 按需）

- [ ] Elasticsearch / MongoDB
- [ ] 配置中心（Nacos/Apollo）
- [ ] 注册中心 + RPC（Nacos + Dubbo）
- [ ] 链路追踪（SkyWalking/Zipkin）
- [ ] 分布式事务（Seata）
- [ ] 任务调度（XXL-Job/Quartz）
- [ ] 国密算法（BouncyCastle）
- [ ] GraphQL

---

## 使用规则（原文档）

1. **新增依赖必须经过必要性评审**：对照上述分级，确认属于 P0/P1/P2，并记录理由。
2. **优先使用 Spring Boot 官方 Starter**：避免版本冲突，利用自动配置。
3. **服务器组件优先使用 Docker 运行**：保证环境一致，减少运维成本。
4. **定期审计依赖体积**：使用 `mvn dependency:tree` 或 `gradle dependencies` 查看传递依赖，移除冗余。
5. **更新版本号时遵循语义化版本**：major.minor.patch，重大升级需充分测试。

> 原文档说明：此文档可作为 AI 编码助手的 Rules 文件，也可作为团队技术选型的基线。如需生成特定项目的依赖清单，请提供 `pom.xml` 或 `build.gradle`。
