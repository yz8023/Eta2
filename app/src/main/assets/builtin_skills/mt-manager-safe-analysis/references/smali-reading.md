# Smali 读码速查

本页是对用户上传 Smali 入门教程的原创摘要，用于理解调用链和核对自有测试工程，不是绕过校验的补丁配方。

## 类、方法与描述符

- Java `com.example.Foo` 写作 `Lcom/example/Foo;`。
- 常见类型：`V` void、`Z` boolean、`I` int、`J` long、`F` float、`D` double、`Ljava/lang/String;` 对象。
- 方法声明形如 `.method public foo(I)Z`，参数在括号内，返回类型在右括号后。
- 实例方法通常含 `p0` 接收者；`p1...` 是参数。寄存器别名和 `.locals` / `.registers` 必须一并核算。

## 常见指令族

- `const*` / `const-string` 加载常量；`move*` 复制寄存器。
- `iget*`/`iput*` 读写实例字段，`sget*`/`sput*` 读写静态字段；后缀需匹配字段类型。
- `invoke-virtual`, `invoke-interface`, `invoke-direct`, `invoke-static`, `invoke-super` 对应不同调用分派。
- `if-eq`, `if-ne`, `if-nez`, `if-eqz` 等跳转到带冒号的标签；修改分支需确认两侧都能到达合法返回。
- `return`, `return-object`, `return-wide`, `return-void` 必须匹配方法签名。

## 修改前检查

1. 对照反编译 Java、Smali 方法签名、字段类型和调用者。
2. 检查寄存器数量、wide 值占两个寄存器、异常区域标签和所有分支目标。
3. 修改后用构建器和静态校验验证 DEX/资源；自有工程应优先在源码层修复并跑测试。
4. 不通过改返回值或 NOP 分支来规避第三方付费、账户、签名、认证或内容保护。

### 参考来源

- 用户上传《【图文教程】教你读懂Smali代码》：https://bbs.binmt.cc/thread-1205-1-1.html
- 用户上传《Smali常用语法基础》：https://bbs.binmt.cc/thread-42382-1-1.html
