# WebLogic data source (replace the DriverManager fallback)

Create a JDBC data source in the WebLogic console: JNDI name `jdbc/pinsDS`, driver Oracle thin (ojdbc7 12.1.0.2),
URL `jdbc:oracle:thin:@//localhost:1521/PINSDEMO`, user/password of the demo schema. The web module (`web.xml`
`resource-ref`) and the BC4J configuration (`bc4j.xcfg`, `JDBCDataSource=java:comp/env/jdbc/pinsDS`) both use it, and
`Db.fromJndi` resolves the same name for the service layer. Never put the password in a file in this repository.
Status: **not run**.
