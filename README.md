# Informix DB Mirror

**Informix DB Mirror** is a **Docker-based Java project** designed to automatically **mirror and synchronize Informix database schemas** into **PostgreSQL**.
It provides a unified, containerized workflow for schema synchronization, enabling reliable data model replication and serving as the backbone for **automatic documentation**, **data analysis**, and **metadata enrichment**.

---

## 🧩 Features

* **Full schema synchronization**: Mirrors Informix tables, columns, and relationships into PostgreSQL.

* **Automatic change detection**: Detects table or column additions, deletions, and data type changes.

* **Table and column tracking**: Maintains a historical log of all synchronization actions.

* **Safe mirroring**: Only PostgreSQL holds comments or manual metadata; these are never overwritten by Informix data.

* **Mirrored hierarchy**:  
  The following structure is created and automatically maintained in PostgreSQL:
  - `databases`
  - `tables`
  - `columns`
  - `sync_log`

* **Incremental updates**: Only changed elements are updated on subsequent syncs.

* **Logs**: Each synchronization automatically updates these tables and inserts detailed entries into `sync_log`.

* **Extensible design**: Serves as a backend for future documentation tools such as SchemaSpy or custom XML generators.

---

## 🚀 Usage

1. **Clone the repository**

   ```bash
   git clone https://github.com/rwxce/informix-docs-sync.git
   cd informix-docs-sync
   ```

2. **Configure environment variables**

   Inside the `envs/` folder there are **two separate environments**:

   1. **`envs/.env_docker`**
      This file is **only for the Docker stack**.
      Do **not rename or copy it**. Simply open it and set the **PostgreSQL user and password** used by the container.

      Example:

      ```bash
      vim envs/.env_docker
      ```

    2. **Informix connection profiles**
    To define Informix connection settings, **copy** the `.env_example` file, **rename it** to match your profile (for example, `.env_analytics`), and then **delete** the original `.env_example` to avoid conflicts.
    Fill in the values as indicated inside the file.
    You can create **as many profiles as needed**, one for **each Informix database** you want to synchronize.

    Example:

    ```bash
    cp envs/.env_example envs/.env_analytics
    rm envs/.env_example
    vim envs/.env_analytics
    ```

3. **Add database drivers**

   You must manually include the JDBC connectors for **Informix**, **PostgreSQL** and **Gson** inside the `lib/` directory at the project root.

   Download them from the official Maven repositories:

   * PostgreSQL driver:
     🔗 [https://repo1.maven.org/maven2/org/postgresql/postgresql/](https://repo1.maven.org/maven2/org/postgresql/postgresql/)

   * Informix driver:
     🔗 [https://repo1.maven.org/maven2/com/ibm/informix/jdbc/](https://repo1.maven.org/maven2/com/ibm/informix/jdbc/)

   * Gson driver:
     🔗 [https://repo1.maven.org/maven2/com/google/code/gson/gson/](https://repo1.maven.org/maven2/com/google/code/gson/gson/)
     
   Place all required `.jar` files in:

   ```
   ./lib/
   ```

4. **Run the synchronization**

   Build and execute the container:

   ```bash
   docker compose build --no-cache
   docker compose up
   ```

5. **View sync logs**

   After execution, check your PostgreSQL database:

   ```sql
   SELECT * FROM sync_log ORDER BY created_at DESC;
   ```

   You can also verify synchronized structures using any SQL client like **DBeaver** or **pgAdmin**.

---

## 🧩 Example Flow

| Step | Action                            | Result                                      |
| ---- | --------------------------------- | ------------------------------------------- |
| 1    | Informix table or column is added | Automatically inserted in PostgreSQL mirror |
| 2    | Column type is modified           | Type is updated and logged                  |
| 3    | Table or column is deleted        | Corresponding entries removed               |
| 4    | PostgreSQL comments edited        | Preserved across future synchronizations    |

---

## 🧰 Technologies

* **Java 17+**
* **JDBC** (Informix + PostgreSQL)
* **Maven**
* **PostgreSQL 13+**
* **Informix 11.50+**

---

## 🧾 License

This project is licensed under the **MIT License**.
See the [LICENSE](LICENSE) file for more details.

---

## 📬 Contact

For questions or suggestions, contact:
**[148581386+rwxce@users.noreply.github.com](mailto:148581386+rwxce@users.noreply.github.com)**
