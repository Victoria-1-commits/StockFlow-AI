"""真实 HTTP/MySQL 验收。仅对专用开发数据库运行，保留测试数据供检查。"""
import argparse
import collections
import concurrent.futures
import json
import math
import os
import platform
import re
import secrets
import socket
import statistics
import subprocess
import threading
import time
import urllib.error
import urllib.request

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--url", default="http://127.0.0.1:8080")
parser.add_argument("--mysql", default="mysql")
parser.add_argument("--compose", action="store_true", help="Use MySQL and Redis through Docker Compose")
parser.add_argument("--db-port", type=int, default=3306)
parser.add_argument("--redis-port", type=int, default=0)
parser.add_argument("--output", help="JSON report filename")
parser.add_argument("--inventory-load", action="store_true", help="Run 100/500/1000 request inventory contention cases")
args = parser.parse_args()
run_id = secrets.token_hex(4)
password = "demo-" + secrets.token_urlsafe(18)
results = []


def request(method, route, token=None, body=None, key=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if key:
        headers["Idempotency-Key"] = key
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(args.url + "/api" + route, data=data, headers=headers, method=method)
    start = time.perf_counter()
    try:
        response = urllib.request.urlopen(req, timeout=45)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        return response.status, json.load(response), (time.perf_counter() - start) * 1000


def expect(response, status, code=None):
    actual, body, _ = response
    if actual != status or (code is not None and body["code"] != code):
        raise AssertionError((actual, body["code"], status, code))
    return body["data"]


def sql(statement):
    if args.compose:
        command = ["docker", "compose", "exec", "-T", "mysql", "sh", "-c",
                   'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -u root --batch --skip-column-names stockflow']
        return subprocess.check_output(command, input=statement, text=True).strip()
    command = [args.mysql, "--protocol=TCP", "-h", "127.0.0.1", "-P", str(args.db_port), "-u",
               os.environ.get("STOCKFLOW_TEST_DB_USER", "root"), "--batch", "--skip-column-names",
               os.environ.get("STOCKFLOW_TEST_DB_NAME", "stockflow"), "-e", statement]
    return subprocess.check_output(command, text=True).strip()


def register(label):
    name = label + "_" + run_id
    login = {"username": name, "password": password}
    registration = {**login, "contact": {"email": "example@example.test", "phone": "13812345678"}}
    profile = expect(request("POST", "/auth/register", body=registration), 201)
    return profile["id"], login, registration


def login(credentials):
    return expect(request("POST", "/auth/login", body=credentials), 200)["accessToken"]


def measure(label, count, workers, job):
    started = time.perf_counter()
    gate = threading.Barrier(min(count, workers))

    def synchronized_start(index):
        if index < workers:
            gate.wait(timeout=15)
        return job(index)

    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
        responses = list(pool.map(synchronized_start, range(count)))
    duration = time.perf_counter() - started
    timings = sorted(item[2] for item in responses)
    breakdown = dict(collections.Counter(f"{item[0]} {item[1]['code']}" for item in responses))
    ok = sum(200 <= item[0] < 300 for item in responses)
    results.append({"scenario": label, "workers": workers, "requests": count, "successful": ok,
                    "duration_seconds": round(duration, 3), "failed": count - ok, "by_status": breakdown, "qps": round(count / duration, 2),
                    "mean_ms": round(statistics.mean(timings), 2),
                    "p95_ms": round(timings[math.ceil(.95 * count) - 1], 2)})
    return responses


def redis(command, key):
    if args.compose:
        result = subprocess.check_output(
            ["docker", "compose", "exec", "-T", "redis", "redis-cli", "--raw", command, key])
        return b":" + result.strip()
    words = [command, key]
    wire = "*" + str(len(words)) + "\r\n" + "".join(
        f"${len(word)}\r\n{word}\r\n" for word in words)
    with socket.create_connection(("127.0.0.1", args.redis_port), timeout=4) as conn:
        conn.sendall(wire.encode())
        return conn.makefile("rb").readline().strip()


def main():
    admin_id, admin_login, _ = register("sf_admin")
    audit_id, audit_login, _ = register("sf_audit")
    user_id, user_login, user_registration = register("sf_user")
    other_id, other_login, _ = register("sf_other")
    sql(f"INSERT INTO sys_user_role VALUES ({int(admin_id)},'ADMIN'),({int(audit_id)},'AUDITOR')")
    admin, auditor, user, other = map(login, (admin_login, audit_login, user_login, other_login))
    expect(request("POST", "/auth/register", body=user_registration), 409, "DUPLICATE")
    expect(request("POST", "/auth/login", body={**user_login, "password": "wrong"}), 401, "AUTH_FAILED")
    expect(request("GET", "/me"), 401, "AUTH_FAILED")
    expect(request("GET", "/me", "not-a-jwt"), 401, "AUTH_FAILED")
    expect(request("GET", "/admin/orders", user), 403, "FORBIDDEN")
    expect(request("GET", "/audit", admin), 403, "FORBIDDEN")
    profile = expect(request("GET", f"/admin/users/{user_id}", admin), 200)
    assert profile["phone"] == "138****5678" and "passwordHash" not in profile
    updated = expect(request("PUT", "/me", user, {"email": "updated@example.test", "phone": "13812345678"}), 200)
    assert updated["email"] == "updated@example.test"
    expect(request("PUT", f"/admin/users/{user_id}/enabled?enabled=false", admin), 200)
    expect(request("GET", "/me", user), 401, "AUTH_FAILED")
    expect(request("PUT", f"/admin/users/{user_id}/enabled?enabled=true", admin), 200)
    expect(request("GET", "/me", user), 200)

    sku = "DEMO_" + run_id
    product = {"sku": sku, "name": "Test Cup", "description": "Fictitious", "price": "12.50"}
    product_id = expect(request("POST", "/products", admin, product), 201)["id"]
    route = f"/products/{product_id}"
    expect(request("GET", route, user), 404, "PRODUCT_MISSING")
    expect(request("PUT", route + "/status?status=ACTIVE", admin), 200)
    assert expect(request("PUT", route, admin, {**product, "name": "Test Cup 2"}), 200)["name"] == "Test Cup 2"
    stock = lambda: expect(request("GET", route + "/stock", user), 200)["availableStock"]
    adjust = lambda delta: expect(request("POST", route + "/adjustments", admin, {"delta": delta}), 200)
    assert stock() == 0
    adjust(20)
    body = {"items": [{"productId": product_id, "quantity": 1}], "recipient": "张三",
            "address": "虚构路 5 号", "phone": "13812345678"}
    create = lambda token, key, data=body: request("POST", "/orders", token, data, key)
    expect(create(user, "bad-qty", {**body, "items": [{"productId": product_id, "quantity": 0}]}), 400)
    expect(create(user, "missing", {**body, "items": [{"productId": 9223372036854775800, "quantity": 1}]}),
           404, "PRODUCT_MISSING")

    empty = expect(request("POST", "/products", admin, {**product, "sku": sku + "_EMPTY"}), 201)["id"]
    expect(request("PUT", f"/products/{empty}/status?status=ACTIVE", admin), 200)
    invalid = {**body, "items": body["items"] + [{"productId": empty, "quantity": 1}]}
    assert empty > product_id
    expect(create(user, "rollback", invalid), 409, "OUT_OF_STOCK")
    assert stock() == 20

    query = lambda _: request("GET", route, user)
    expect(query(0), 200)
    if args.redis_port or args.compose:
        key = f"stockflow:public-product:v1:{product_id}"
        assert redis("EXISTS", key) == b":1"
        cold = []
        for index in range(30):
            redis("DEL", key)
            cold.append(query(index))
        timings = sorted(row[2] for row in cold)
        for response in cold:
            expect(response, 200)
        results.append({"scenario": "cache_cold_serial", "workers": 1, "requests": 30, "successful": 30,
                        "failed": 0, "by_status": {"200 OK": 30},
                        "qps": round(30000 / sum(timings), 2), "mean_ms": round(statistics.mean(timings), 2),
                        "p95_ms": round(timings[28], 2)})
        measure("cache_warm_serial", 30, 1, query)
        expect(request("PUT", route, admin, {**product, "name": "Test Cup 3"}), 200)
        assert redis("EXISTS", key) == b":0"
        assert expect(query(0), 200)["name"] == "Test Cup 3"
    measure("product_detail", 100, 16, query)

    tokens = [user, other] + [login(register(f"sf_buyer{i}")[1]) for i in range(18)]
    burst = measure("stock_20_orders_100", 100, 100,
                    lambda i: create(tokens[i % len(tokens)], f"burst-{run_id}-{i}"))
    successful = [item for item in burst if item[0] == 200]
    assert len(successful) == 20, results[-1]
    for item in burst:
        if item[0] != 200:
            expect(item, 409, "OUT_OF_STOCK")
    assert stock() == 0
    # 与真实数据库流水交叉核对，确认回滚和并发请求没有多写。
    assert sql(f"SELECT COUNT(*),SUM(delta) FROM inventory_log WHERE product_id={int(product_id)} "
               "AND reason='ORDER_RESERVE'") == "20\t-20"
    assert sql(f"SELECT COUNT(*),SUM(quantity) FROM order_item WHERE product_id={int(product_id)}") == "20\t20"
    results[-1]["final_stock"] = stock()

    adjust(21)
    ids = measure("multi_user_orders", 20, 20,
                  lambda i: create(tokens[i], f"multi-{run_id}-{i}"))
    for item in ids:
        expect(item, 200)
    results[-1]["final_stock"] = stock()
    repeats = measure("same_idempotency_key", 32, 16, lambda _: create(user, "same"))
    ids = {expect(response, 200)["id"] for response in repeats}
    assert len(ids) == 1 and stock() == 0
    results[-1]["final_stock"] = stock()
    order_id = ids.pop()
    assert re.fullmatch(r"[a-f0-9-]{36}", order_id)
    expect(create(user, "same", {**body, "recipient": "李四"}), 409, "IDEMPOTENCY_CONFLICT")
    order_route = "/orders/" + order_id
    expect(request("GET", order_route, other), 403, "FORBIDDEN")
    masked = expect(request("GET", "/admin" + order_route, admin), 200)
    assert masked["phone"] == "138****5678" and masked["address"] == "***"
    expect(request("POST", "/admin" + order_route + "/ship", admin), 409, "INVALID_STATE")
    payment = expect(request("POST", order_route + "/demo-payment", user), 200)
    assert payment["status"] == "PAID"
    expect(request("POST", order_route + "/demo-payment", user), 200)
    cancels = measure("cancel_race", 32, 16, lambda _: request("POST", order_route + "/cancel", user))
    for item in cancels:
        assert expect(item, 200)["status"] == "CANCELLED"
    assert stock() == 1
    assert sql(f"SELECT COUNT(*) FROM inventory_log WHERE order_id='{order_id}' AND reason='ORDER_RELEASE'") == "1"
    results[-1]["final_stock"] = stock()
    completed = expect(create(user, "fulfill"), 200)["id"]
    route2 = "/orders/" + completed
    expect(request("POST", route2 + "/demo-payment", user), 200)
    expect(request("POST", "/admin" + route2 + "/ship", admin), 200)
    expect(request("POST", route2 + "/cancel", user), 409, "INVALID_STATE")
    assert expect(request("POST", route2 + "/complete", user), 200)["status"] == "COMPLETED"
    denied = expect(request("GET", "/audit?action=READ_ORDER", auditor), 200)["items"]
    assert any(event["outcome"] == "FAILED" and event["resourceId"] == order_id and event["actor"] == other_id for event in denied)
    report = {"run": run_id, "platform": platform.platform(), "cpu": platform.processor(),
              "logical_processors": os.cpu_count(), "client": args.url, "concurrent_buyers": len(tokens),
              "database": sql("SELECT VERSION()"), "results": results}
    output = json.dumps(report, indent=2, ensure_ascii=False)
    print(output)
    if args.output:
        with open(args.output, "w", encoding="utf-8") as report_file:
            report_file.write(output + "\n")


def inventory_load():
    admin_id, credentials, _ = register("sf_admin")
    sql(f"INSERT INTO sys_user_role VALUES ({int(admin_id)},'ADMIN')")
    admin = login(credentials)
    buyers = [login(register(f"sf_buyer{i}")[1]) for i in range(20)]
    for count, workers in [(100, 100), (500, 100), (1000, 150)]:
        sku = f"BENCH_{run_id}_{count}"
        product = expect(request("POST", "/products", admin, {
            "sku": sku, "name": "Contention fixture", "description": "Synthetic load test", "price": "19.90"
        }), 201)
        route = f"/products/{product['id']}"
        expect(request("PUT", route + "/status?status=ACTIVE", admin), 200)
        expect(request("POST", route + "/adjustments", admin, {"delta": 10}), 200)
        body = {"items": [{"productId": product["id"], "quantity": 1}],
                "recipient": "Test Buyer", "address": "Demo Address", "phone": "13812345678"}
        measure("inventory_contention", count, workers,
                lambda n: request("POST", "/orders", buyers[n % len(buyers)],body,key=f"load-{count}-{n}"))
        result=results[-1]
        result["initial_stock"]=10
        result["business_rejections"]=result["by_status"].get("409 OUT_OF_STOCK",0)
        result["unexpected_responses"]=count-result["successful"]-result["business_rejections"]
        result["final_stock"]=expect(request("GET",route+"/stock",admin),200)["availableStock"]
    report={"platform":platform.platform(),"logical_processors":os.cpu_count(),
            "mysql":sql("SELECT VERSION()"),"buyer_accounts":len(buyers),"scenarios":results}
    output=json.dumps(report,indent=2)
    print(output)
    if args.output:
        with open(args.output,"w",encoding="utf-8") as file:
            file.write(output+"\n")
    assert all(row["successful"]==10 and row["final_stock"]==0 and row["unexpected_responses"]==0 for row in results)


if __name__ == "__main__":
    inventory_load() if args.inventory_load else main()
