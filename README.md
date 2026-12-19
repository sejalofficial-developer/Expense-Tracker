\# Expense Tracker



A Java-based Expense Tracker application with a modern web interface and a console-based menu system. It helps users manage income, expenses, monthly budgets, and financial reports.



\## Features



\- Add Income and Expenses

\- View All Transactions

\- Financial Summary

\- Filter Transactions by Type, Category and Month

\- Edit and Delete Transactions

\- Monthly Budget Management

\- Budget Alerts

\- Export Monthly Financial Reports

\- CSV File Storage

\- Input Validation

\- Modern Web Interface



\## Technologies Used



\- Java

\- HTML5

\- CSS3

\- JavaScript

\- Java Built-in HTTP Server

\- CSV File Handling



\## Project Structure



```text

Expense-Tracker/

├── src/

│   └── com/expensetracker/

│       ├── Main.java

│       ├── model/

│       ├── service/

│       ├── util/

│       └── web/

├── web/

│   └── index.html

├── .gitignore

└── README.md

```



\## How to Run



\### Prerequisites

\- Java JDK 8 or above



\### Compile



```bash

javac -d out -sourcepath src src/com/expensetracker/Main.java src/com/expensetracker/web/WebServer.java

```



\### Run Console Application



```bash

java -cp out com.expensetracker.Main

```



\### Run Web Application



```bash

java -cp out com.expensetracker.web.WebServer

```



Open your browser and visit:



http://localhost:8080



\## Data Storage



Transaction and budget information is stored locally using CSV files.



\## Author



Sejal Yadav


## Screenshots

### Dashboard
![Dashboard](screenshots/Dashboard.png)
